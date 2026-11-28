// A screen recording (mp4) → a small animated GIF, with macOS frameworks only (AVFoundation reads, ImageIO writes and
// picks each frame's palette). Small because a frame stores only the 4×4 blocks that changed (the rest transparent,
// so the GIF keeps the previous picture there) and a run of full-screen changes (a page transition) becomes one cut.
//   swiftc -O mp4gif.swift -o mp4gif
//   mp4gif <in.mp4> <out.gif> [width=800] [fps=10] [from=0] [to=end] [threshold=6]
import AVFoundation
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let a = CommandLine.arguments
guard a.count >= 3 else {
  FileHandle.standardError.write("usage: mp4gif <in.mp4> <out.gif> [width] [fps] [from] [to] [threshold]\n".data(using: .utf8)!)
  exit(2)
}
let width = a.count > 3 ? Int(a[3])! : 800
let fps = a.count > 4 ? Double(a[4])! : 10
let from = a.count > 5 ? Double(a[5])! : 0
let threshold = a.count > 7 ? Int(a[7])! : 6
let block = 4
let fullChange = 0.4   // a frame that changes more than this share of the blocks is part of a transition

let asset = AVURLAsset(url: URL(fileURLWithPath: a[1]))
let duration = try await asset.load(.duration).seconds
let to = a.count > 6 ? min(Double(a[6])!, duration) : duration
let track = try await asset.loadTracks(withMediaType: .video)[0]
let size = try await track.load(.naturalSize)
let height = Int((Double(width) * Double(size.height) / Double(size.width)).rounded()) & ~1
let gen = AVAssetImageGenerator(asset: asset)
gen.requestedTimeToleranceBefore = .zero
gen.requestedTimeToleranceAfter = .zero
let space = CGColorSpace(name: CGColorSpace.sRGB)!
let info = CGImageAlphaInfo.premultipliedLast.rawValue

// 1. Every frame at the output size (RGBA).
var frames: [[UInt8]] = []
var t = from
while t < to - 0.001 {
  let (image, _) = try await gen.image(at: CMTime(seconds: t, preferredTimescale: 600))
  let ctx = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                      space: space, bitmapInfo: info)!
  ctx.interpolationQuality = .high
  ctx.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
  frames.append(Array(UnsafeBufferPointer(start: ctx.data!.assumingMemoryBound(to: UInt8.self), count: width * height * 4)))
  t += 1 / fps
}

let bw = (width + block - 1) / block, bh = (height + block - 1) / block

// The blocks of `cur` that differ from `ref` by more than the threshold in any channel of any pixel.
func changed(_ cur: [UInt8], _ ref: [UInt8]) -> [Bool] {
  var out = [Bool](repeating: false, count: bw * bh)
  cur.withUnsafeBufferPointer { c in
    ref.withUnsafeBufferPointer { r in
      for y in 0..<height {
        let row = y * width * 4, by = (y / block) * bw
        for x in 0..<width {
          let i = row + x * 4
          if out[by + x / block] { continue }
          if abs(Int(c[i]) - Int(r[i])) > threshold || abs(Int(c[i + 1]) - Int(r[i + 1])) > threshold
            || abs(Int(c[i + 2]) - Int(r[i + 2])) > threshold { out[by + x / block] = true }
        }
      }
    }
  }
  return out
}
func share(_ m: [Bool]) -> Double { Double(m.filter { $0 }.count) / Double(m.count) }

// 2. Transitions: frames that change most of the picture, less than 0.4 s apart, form one; everything from its first
// to its last such frame is dropped (frames in between that only the fairy changed too), so a fade becomes a cut.
let source = (0..<frames.count).map { $0 == 0 ? 1.0 : share(changed(frames[$0], frames[$0 - 1])) }
let full = (1..<frames.count).filter { source[$0] > fullChange }
let gap = Int((0.4 * fps).rounded())
var drop = [Bool](repeating: false, count: frames.count)
var k = 0
while k < full.count {
  var e = k
  while e + 1 < full.count, full[e + 1] - full[e] <= gap { e += 1 }
  for i in full[k]..<full[e] { drop[i] = true }
  k = e + 1
}

// 3. Frames as the GIF stores them: only the changed blocks, the rest transparent; unchanged frames extend the last.
var canvas = [UInt8](repeating: 0, count: width * height * 4)
var out: [(pixels: [UInt8], delay: Double)] = []
for i in 0..<frames.count {
  if drop[i] { out[out.count - 1].delay += 1 / fps; continue }
  let mask = i == 0 ? [Bool](repeating: true, count: bw * bh) : changed(frames[i], canvas)
  if i > 0, !mask.contains(true) { out[out.count - 1].delay += 1 / fps; continue }
  var px = [UInt8](repeating: 0, count: width * height * 4)
  let f = frames[i]
  for y in 0..<height {
    let by = (y / block) * bw
    for x in 0..<width where mask[by + x / block] {
      let p = (y * width + x) * 4
      px[p] = f[p]; px[p + 1] = f[p + 1]; px[p + 2] = f[p + 2]; px[p + 3] = 255
      canvas[p] = f[p]; canvas[p + 1] = f[p + 1]; canvas[p + 2] = f[p + 2]
    }
  }
  out.append((px, 1 / fps))
}

// 4. The GIF: endless loop, delays in 1/100 s.
let data = NSMutableData()
let dest = CGImageDestinationCreateWithData(data as CFMutableData, UTType.gif.identifier as CFString, out.count, nil)!
CGImageDestinationSetProperties(dest, [kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFLoopCount: 0]] as CFDictionary)
for (i, f) in out.enumerated() {
  var px = f.pixels
  let ctx = CGContext(data: &px, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                      space: space, bitmapInfo: info)!
  let delay = (f.delay * 100).rounded() / 100 + (i == out.count - 1 ? 1.5 : 0)   // rest on the last picture
  CGImageDestinationAddImage(dest, ctx.makeImage()!, [kCGImagePropertyGIFDictionary: [
    kCGImagePropertyGIFDelayTime: delay, kCGImagePropertyGIFUnclampedDelayTime: delay]] as CFDictionary)
}
guard CGImageDestinationFinalize(dest) else { print("could not encode the GIF"); exit(1) }

// 5. ImageIO marks frames with transparency "restore to background"; they must stay ("do not dispose", 1), so the
// transparent blocks show the previous picture. Walks the GIF's blocks and patches every graphic control extension.
var gif = [UInt8](data as Data)
func skipColorTable(_ flags: UInt8, _ at: Int) -> Int { flags & 0x80 != 0 ? at + 3 * (1 << (Int(flags & 7) + 1)) : at }
func skipSubBlocks(_ at: Int) -> Int { var p = at; while gif[p] != 0 { p += Int(gif[p]) + 1 }; return p + 1 }
var p = skipColorTable(gif[10], 13)
var patched = 0
while p < gif.count, gif[p] != 0x3B {
  if gif[p] == 0x21 {
    if gif[p + 1] == 0xF9 { gif[p + 3] = (gif[p + 3] & ~0x1C) | (1 << 2); patched += 1 }
    p = skipSubBlocks(p + 2)
  } else if gif[p] == 0x2C {
    p = skipSubBlocks(skipColorTable(gif[p + 9], p + 10) + 1)
  } else { print("unexpected GIF block \(gif[p]) at \(p)"); exit(1) }
}
try Data(gif).write(to: URL(fileURLWithPath: a[2]))
print("\(frames.count) frames read, \(out.count) written (\(patched) patched), \(width)×\(height), \(gif.count / 1024) KB")

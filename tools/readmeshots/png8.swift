// A screenshot → a 256-colour PNG at a given width, with macOS frameworks only (CoreGraphics scales, ImageIO writes):
// palette by median cut over a 5-bit histogram, refined by k-means, mild Floyd–Steinberg dithering. About a third of
// the size of a full-colour PNG for Navi's pictures.
//   swiftc -O png8.swift -o png8 ; png8 <in.png> <out.png> [width=1280]
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let a = CommandLine.arguments
guard a.count >= 3, let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: a[1]) as CFURL, nil),
      let image = CGImageSourceCreateImageAtIndex(src, 0, nil) else {
  FileHandle.standardError.write("usage: png8 <in.png> <out.png> [width]\n".data(using: .utf8)!); exit(2)
}
let w = a.count > 3 ? Int(a[3])! : 1280
let h = Int((Double(w) * Double(image.height) / Double(image.width)).rounded())
let srgb = CGColorSpace(name: CGColorSpace.sRGB)!
let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: srgb,
                    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
ctx.interpolationQuality = .high
ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
let px = UnsafeBufferPointer(start: ctx.data!.assumingMemoryBound(to: UInt8.self), count: w * h * 4)

// Histogram of 5-bit colours with their exact sums.
struct Bin { var n = 0.0, r = 0.0, g = 0.0, b = 0.0 }
var bins = [Bin](repeating: Bin(), count: 32768)
for i in stride(from: 0, to: px.count, by: 4) {
  let k = Int(px[i] >> 3) << 10 | Int(px[i + 1] >> 3) << 5 | Int(px[i + 2] >> 3)
  bins[k].n += 1; bins[k].r += Double(px[i]); bins[k].g += Double(px[i + 1]); bins[k].b += Double(px[i + 2])
}
let used = bins.indices.filter { bins[$0].n > 0 }
func mean(_ k: Int) -> [Double] { [bins[k].r / bins[k].n, bins[k].g / bins[k].n, bins[k].b / bins[k].n] }

// Median cut: split the box with the most pixels × spread along its widest channel, at the pixel median.
var boxes: [[Int]] = [used]
while boxes.count < 256 {
  var best = -1, bestScore = 0.0, bestAxis = 0
  for (i, box) in boxes.enumerated() where box.count > 1 {
    var lo = [255.0, 255, 255], hi = [0.0, 0, 0], n = 0.0
    for k in box { let m = mean(k); for c in 0..<3 { lo[c] = min(lo[c], m[c]); hi[c] = max(hi[c], m[c]) }; n += bins[k].n }
    let spread = (0..<3).map { hi[$0] - lo[$0] }, axis = spread.firstIndex(of: spread.max()!)!
    if n * spread[axis] > bestScore { bestScore = n * spread[axis]; best = i; bestAxis = axis }
  }
  if best < 0 { break }
  let sorted = boxes[best].sorted { mean($0)[bestAxis] < mean($1)[bestAxis] }
  let total = sorted.reduce(0.0) { $0 + bins[$1].n }
  var acc = 0.0, cut = 1
  for (j, k) in sorted.enumerated() { acc += bins[k].n; if acc >= total / 2 { cut = max(1, min(j + 1, sorted.count - 1)); break } }
  boxes[best] = Array(sorted[..<cut]); boxes.append(Array(sorted[cut...]))
}
var palette: [[Double]] = boxes.map { box in
  let n = box.reduce(0.0) { $0 + bins[$1].n }
  return [box.reduce(0.0) { $0 + bins[$1].r } / n, box.reduce(0.0) { $0 + bins[$1].g } / n, box.reduce(0.0) { $0 + bins[$1].b } / n]
}
func nearest(_ r: Double, _ g: Double, _ b: Double) -> Int {
  var best = 0, d = Double.infinity
  for (i, p) in palette.enumerated() {
    let e = (p[0] - r) * (p[0] - r) + (p[1] - g) * (p[1] - g) + (p[2] - b) * (p[2] - b)
    if e < d { d = e; best = i }
  }
  return best
}
// k-means over the histogram.
for _ in 0..<4 {
  var sums = [[Double]](repeating: [0, 0, 0, 0], count: palette.count)
  for k in used { let m = mean(k), i = nearest(m[0], m[1], m[2]); sums[i][0] += bins[k].r; sums[i][1] += bins[k].g; sums[i][2] += bins[k].b; sums[i][3] += bins[k].n }
  for i in palette.indices where sums[i][3] > 0 { palette[i] = [sums[i][0] / sums[i][3], sums[i][1] / sums[i][3], sums[i][2] / sums[i][3]] }
}

// Map with Floyd–Steinberg at 3/4 strength (full strength makes gradients noisy and the file larger).
let strength = 0.75
var cache = [Int16](repeating: -1, count: 1 << 18)   // nearest entry per 6-bit colour
var err = [Double](repeating: 0, count: (w + 2) * 2 * 3)
var out = [UInt8](repeating: 0, count: w * h)
for y in 0..<h {
  let cur = (y & 1) * (w + 2) * 3, next = ((y + 1) & 1) * (w + 2) * 3
  for i in 0..<((w + 2) * 3) { err[next + i] = 0 }
  for x in 0..<w {
    let p = (y * w + x) * 4, e = cur + (x + 1) * 3
    let r = min(255, max(0, Double(px[p]) + err[e])), g = min(255, max(0, Double(px[p + 1]) + err[e + 1])),
        b = min(255, max(0, Double(px[p + 2]) + err[e + 2]))
    let key = (Int(r) >> 2) << 12 | (Int(g) >> 2) << 6 | Int(b) >> 2
    if cache[key] < 0 { cache[key] = Int16(nearest(r, g, b)) }
    let i = Int(cache[key]); out[y * w + x] = UInt8(i)
    let q = [(r - palette[i][0]) * strength, (g - palette[i][1]) * strength, (b - palette[i][2]) * strength]
    for c in 0..<3 {
      err[e + 3 + c] += q[c] * 7 / 16
      err[next + x * 3 + c] += q[c] * 3 / 16
      err[next + (x + 1) * 3 + c] += q[c] * 5 / 16
      err[next + (x + 2) * 3 + c] += q[c] / 16
    }
  }
}

// An indexed CGImage: ImageIO writes it as a palette PNG.
var table = [UInt8](repeating: 0, count: 256 * 3)
for (i, p) in palette.enumerated() { for c in 0..<3 { table[i * 3 + c] = UInt8(max(0, min(255, p[c].rounded()))) } }
let indexed = CGColorSpace(indexedBaseSpace: srgb, last: palette.count - 1, colorTable: table)!
let result = CGImage(width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 8, bytesPerRow: w, space: indexed,
                     bitmapInfo: [], provider: CGDataProvider(data: Data(out) as CFData)!, decode: nil,
                     shouldInterpolate: false, intent: .defaultIntent)!
let dest = CGImageDestinationCreateWithURL(URL(fileURLWithPath: a[2]) as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(dest, result, nil)
guard CGImageDestinationFinalize(dest) else { print("could not write \(a[2])"); exit(1) }

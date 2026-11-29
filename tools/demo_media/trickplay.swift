// Trickplay tiles for the demo player (G3): frames of a clip every INTERVAL seconds, WIDTH px wide, COLS × ROWS to a
// JPEG tile like Jellyfin's (`<prefix>-<n>.jpg`). Run by demo_media.py fetch (macOS: AVFoundation, no ffmpeg needed):
//   swift trickplay.swift <clip.mp4> <out-prefix> <interval-s> <width> <cols> <rows>
import AVFoundation
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let a = CommandLine.arguments
guard a.count == 7, let interval = Double(a[3]), let width = Int(a[4]), let cols = Int(a[5]), let rows = Int(a[6]) else {
    FileHandle.standardError.write("usage: trickplay.swift <clip> <out-prefix> <interval-s> <width> <cols> <rows>\n".data(using: .utf8)!)
    exit(2)
}
let asset = AVURLAsset(url: URL(fileURLWithPath: a[1]))
let duration = CMTimeGetSeconds(asset.duration)
let gen = AVAssetImageGenerator(asset: asset)
gen.appliesPreferredTrackTransform = true
gen.requestedTimeToleranceBefore = .zero
gen.requestedTimeToleranceAfter = .zero
let size = asset.tracks(withMediaType: .video).first.map { $0.naturalSize } ?? CGSize(width: 16, height: 9)
let height = Int((Double(width) * Double(size.height) / Double(size.width)).rounded())
gen.maximumSize = CGSize(width: width, height: height)
let count = Int(duration / interval)
let perTile = cols * rows
var tile = 0
var start = 0
while start < count {
    let n = min(perTile, count - start)
    let usedRows = (n + cols - 1) / cols
    let ctx = CGContext(data: nil, width: cols * width, height: usedRows * height, bitsPerComponent: 8, bytesPerRow: 0,
                        space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    for i in 0..<n {
        let t = CMTime(seconds: Double(start + i) * interval, preferredTimescale: 600)
        guard let img = try? gen.copyCGImage(at: t, actualTime: nil) else { continue }
        let x = (i % cols) * width
        let y = (usedRows - 1 - i / cols) * height // CoreGraphics counts from the bottom
        ctx.draw(img, in: CGRect(x: x, y: y, width: width, height: height))
    }
    let url = URL(fileURLWithPath: "\(a[2])-\(tile).jpg")
    let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.jpeg.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(dest, ctx.makeImage()!, [kCGImageDestinationLossyCompressionQuality: 0.8] as CFDictionary)
    CGImageDestinationFinalize(dest)
    tile += 1
    start += perTile
}
print("trickplay \(count) frames of \(width)x\(height) every \(interval) s in \(tile) tiles → \(a[2])-*.jpg")

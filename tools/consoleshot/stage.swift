// Stages a console's freestanding rendering (art/sources/<id>_render.png: the device and its controller on a transparent
// 1672 × 941 canvas, the owner's renderings of 2026-11-27) as Spielen shows it (renderings 16-a1 and 17-a2b):
// the product on the 1920 × 1080 canvas standing on the floor line, with its floor shadow and a short reflection, cropped
// to the stage the launcher draws it in (ConsoleStage, ui/pages/Play.kt). The haze behind it is drawn by the launcher
// (gradients), not baked here.
//   stage <render.png> <out.png>
import Foundation
import CoreGraphics
import ImageIO
import UniformTypeIdentifiers

/** The stage on the canvas (design px); ConsoleStage in ui/pages/Play.kt draws the picture at the same place. */
let stage = CGRect(x: 900, y: 90, width: 1020, height: 680)
let W = 1920, H = 1080
/** Where every console stands: centred under the haze (ui/pages/Play.kt HAZE_*, 1380), its lowest point on the floor line. */
let centreX: CGFloat = 1380, floor: CGFloat = 650
/** The largest box a console fills (design px): a tower reaches the full height, a wide console the full width. */
let maxW: CGFloat = 660, maxH: CGFloat = 485

let args = CommandLine.arguments
guard args.count == 3, let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: args[1]) as CFURL, nil),
      let raw = CGImageSourceCreateImageAtIndex(src, 0, nil) else {
    print("usage: stage <render.png> <out.png>"); exit(2)
}
let space = CGColorSpace(name: CGColorSpace.sRGB)!

/**
 * The rendering made solid where it is meant to be (its device is ≈ 253 of 255 opaque, so the haze would shine through)
 * and the box of what it shows (alpha above 16, top-down).
 */
func solid(_ img: CGImage) -> (CGImage, CGRect) {
    let w = img.width, h = img.height
    let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: space,
                      bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    c.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
    let buf = c.data!.bindMemory(to: UInt8.self, capacity: w * h * 4)
    var minX = w, minY = h, maxX = -1, maxY = -1
    for y in 0..<h {
        for x in 0..<w {
            let i = (y * w + x) * 4
            let a = Int(buf[i + 3])
            if a == 0 { continue }
            // Premultiplied: scaling all four channels keeps the colour and raises the alpha (253 → 255).
            let k = min(255.0, Double(a) * 255.0 / 250.0) / Double(a)
            for j in 0..<4 { buf[i + j] = UInt8(min(255.0, (Double(buf[i + j]) * k).rounded())) }
            if a > 16 { minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y) }
        }
    }
    guard maxX >= 0 else { print("empty rendering"); exit(2) }
    // The bitmap's first row is the picture's top.
    return (c.makeImage()!, CGRect(x: minX, y: minY, width: maxX - minX + 1, height: maxY - minY + 1))
}

let (cut, shown) = solid(raw)
let ctx = CGContext(data: nil, width: W, height: H, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
// Top-down coordinates like the renderings' CSS.
ctx.translateBy(x: 0, y: CGFloat(H))
ctx.scaleBy(x: 1, y: -1)
ctx.interpolationQuality = .high

func rgba(_ hex: UInt32) -> CGColor {
    CGColor(colorSpace: space, components: [CGFloat(hex >> 24 & 255) / 255, CGFloat(hex >> 16 & 255) / 255,
                                            CGFloat(hex >> 8 & 255) / 255, CGFloat(hex & 255) / 255])!
}

func gradient(_ stops: [(UInt32, CGFloat)]) -> CGGradient {
    CGGradient(colorsSpace: space, colors: stops.map { rgba($0.0) } as CFArray, locations: stops.map { $0.1 })!
}

/** An image upright in [r] (top-down coordinates). */
func draw(_ img: CGImage, _ r: CGRect) {
    ctx.saveGState()
    ctx.translateBy(x: r.minX, y: r.maxY)
    ctx.scaleBy(x: 1, y: -1)
    ctx.draw(img, in: CGRect(x: 0, y: 0, width: r.width, height: r.height))
    ctx.restoreGState()
}

/** A radial gradient on an ellipse ([rx], [ry] = the 100 % radii) about [cx], [cy], clipped to [clip]. */
func ellipse(_ cx: CGFloat, _ cy: CGFloat, _ rx: CGFloat, _ ry: CGFloat, _ stops: [(UInt32, CGFloat)], clip: CGRect) {
    ctx.saveGState()
    ctx.clip(to: clip)
    ctx.translateBy(x: cx, y: cy)
    ctx.scaleBy(x: rx, y: ry)
    ctx.drawRadialGradient(gradient(stops), startCenter: .zero, startRadius: 0, endCenter: .zero, endRadius: 1, options: [])
    ctx.restoreGState()
}

/** Keeps what is drawn in the current layer only as much as a linear alpha gradient from [a] to [b] says. */
func fade(_ a: CGPoint, _ b: CGPoint, _ stops: [(UInt32, CGFloat)]) {
    ctx.saveGState()
    ctx.setBlendMode(.destinationIn)
    ctx.drawLinearGradient(gradient(stops), start: a, end: b, options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
    ctx.restoreGState()
}

// The rendering scaled so what it shows fills the box, centred on centreX, its lowest point on the floor line.
let s = min(maxW / shown.width, maxH / shown.height)
let img = CGRect(x: centreX - shown.midX * s, y: floor - shown.maxY * s, width: CGFloat(cut.width) * s,
                 height: CGFloat(cut.height) * s)
let width = shown.width * s
// Floor shadow (16-a1: 470 × 52 under a 383 px wide PS5, farthest-corner ellipse), as wide as the console's footprint.
let sh = CGRect(x: centreX - width * 0.62, y: floor - 26, width: width * 1.24, height: 52)
ellipse(sh.midX, sh.midY, sh.width / 2 * 2.squareRoot(), sh.height / 2 * 2.squareRoot(),
        [(0x1b284866, 0), (0x1b284826, 0.45), (0x1b284800, 0.72)], clip: sh)
// A short reflection: the picture mirrored on the floor line, 44 px, 30 % fading out.
let band = CGRect(x: img.minX, y: floor, width: img.width, height: 44)
ctx.beginTransparencyLayer(auxiliaryInfo: nil)
ctx.saveGState()
ctx.clip(to: band)
ctx.translateBy(x: 0, y: 2 * floor)
ctx.scaleBy(x: 1, y: -1)
draw(cut, img)
ctx.restoreGState()
fade(CGPoint(x: 0, y: band.minY), CGPoint(x: 0, y: band.maxY), [(0x0000004d, 0), (0x00000000, 1)])
ctx.endTransparencyLayer()
draw(cut, img)

let out = ctx.makeImage()!.cropping(to: stage)!
let dst = CGImageDestinationCreateWithURL(URL(fileURLWithPath: args[2]) as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(dst, out, nil)
CGImageDestinationFinalize(dst)
print("ok", (args[2] as NSString).lastPathComponent, Int(width), "×", Int(shown.height * s))

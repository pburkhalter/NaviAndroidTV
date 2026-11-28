package main

import (
	"strings"
	"unicode/utf8"
)

// main is never called: the package is built with -buildmode=c-shared and used through jni_android.go.
func main() {}

// asciiJSON escapes every non-ASCII rune of a JSON text as \uXXXX (surrogate pairs above U+FFFF). JNI's NewStringUTF
// takes "modified UTF-8", which differs from Go's UTF-8 for those runes; ASCII is the same in both.
func asciiJSON(b []byte) string {
	ascii := true
	for _, c := range b {
		if c >= utf8.RuneSelf {
			ascii = false
			break
		}
	}
	if ascii {
		return string(b)
	}
	const hexDigits = "0123456789abcdef"
	var sb strings.Builder
	sb.Grow(len(b) + 16)
	esc := func(r rune) {
		sb.WriteString(`\u`)
		for shift := 12; shift >= 0; shift -= 4 {
			sb.WriteByte(hexDigits[(r>>uint(shift))&0xF])
		}
	}
	for _, r := range string(b) {
		switch {
		case r < utf8.RuneSelf:
			sb.WriteByte(byte(r))
		case r > 0xFFFF:
			r -= 0x10000
			esc(0xD800 + (r>>10)&0x3FF)
			esc(0xDC00 + r&0x3FF)
		default:
			esc(r)
		}
	}
	return sb.String()
}

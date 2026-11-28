//go:build android

package main

// The JNI surface of libnavitailnet.so: static native methods of
// ch.pburkhalter.navitv.plugin.tailscale.TailnetNative, JSON strings in and out (ASCII only, see asciiJSON), so no
// generated glue (gomobile) and no Java objects cross the boundary.

/*
#cgo LDFLAGS: -llog
#include <jni.h>
#include <stdlib.h>
#include <android/log.h>

static const char *navi_chars(JNIEnv *env, jstring s) { return s ? (*env)->GetStringUTFChars(env, s, NULL) : NULL; }
static void navi_release(JNIEnv *env, jstring s, const char *c) { if (s && c) (*env)->ReleaseStringUTFChars(env, s, c); }
static jstring navi_string(JNIEnv *env, const char *c) { return (*env)->NewStringUTF(env, c); }
static void navi_log(int prio, const char *msg) { __android_log_write(prio, "NaviTailnet", msg); }
*/
import "C"

import (
	"encoding/json"
	"fmt"
	"net"
	"net/netip"
	"runtime/debug"
	"sync/atomic"
	"time"
	"unsafe"

	"tailscale.com/net/netmon"
)

var node = NewNode(func(format string, args ...any) { logcat(C.ANDROID_LOG_INFO, fmt.Sprintf(format, args...)) })

// defaultIf is the default network's interface name as Android reports it (TailnetNative.network).
var defaultIf atomic.Value

func init() {
	// The box has 1.5 GB (low_ram) and runs Navi next to this process: collect earlier than Go's default (heap twice
	// the live data) and harder near a soft limit; the netstack's per-connection buffers come on top while streaming.
	debug.SetGCPercent(50)
	debug.SetMemoryLimit(48 << 20)
	// Android denies apps the netlink route socket, so Go's net.Interfaces fails and netmon would not start. Like
	// Tailscale's own app, Navi names the interface (from Java's ConnectivityManager); its addresses are the source
	// addresses the kernel picks for an outbound socket (dialing UDP sends nothing; see feature/androidbin).
	netmon.RegisterInterfaceGetter(androidInterfaces)
}

func androidInterfaces() ([]netmon.Interface, error) {
	name, _ := defaultIf.Load().(string)
	if name == "" {
		name = "android"
	}
	var addrs []net.Addr
	if ip, ok := outboundIP("udp4", "8.8.8.8:53"); ok {
		addrs = append(addrs, &net.IPNet{IP: ip.AsSlice(), Mask: net.CIDRMask(32, 32)})
	}
	if ip, ok := outboundIP("udp6", "[2001:4860:4860::8888]:53"); ok {
		addrs = append(addrs, &net.IPNet{IP: ip.AsSlice(), Mask: net.CIDRMask(128, 128)})
	}
	if len(addrs) == 0 {
		return nil, nil // offline: no interface is up
	}
	return []netmon.Interface{{
		Interface: &net.Interface{Index: 1, MTU: 1500, Name: name, Flags: net.FlagUp | net.FlagRunning},
		AltAddrs:  addrs,
	}}, nil
}

func outboundIP(network, addr string) (netip.Addr, bool) {
	c, err := (&net.Dialer{Timeout: 2 * time.Second}).Dial(network, addr)
	if err != nil {
		return netip.Addr{}, false
	}
	defer c.Close()
	ua, ok := c.LocalAddr().(*net.UDPAddr)
	if !ok {
		return netip.Addr{}, false
	}
	ip, ok := netip.AddrFromSlice(ua.IP)
	if !ok || ip.Unmap().IsLoopback() || ip.Unmap().IsUnspecified() {
		return netip.Addr{}, false
	}
	return ip.Unmap(), true
}

func logcat(prio C.int, msg string) {
	c := C.CString(msg)
	C.navi_log(prio, c)
	C.free(unsafe.Pointer(c))
}

func goString(env *C.JNIEnv, s C.jstring) string {
	c := C.navi_chars(env, s)
	if c == nil {
		return ""
	}
	defer C.navi_release(env, s, c)
	return C.GoString(c)
}

func jstring(env *C.JNIEnv, v any) C.jstring {
	b, err := json.Marshal(v)
	if err != nil {
		b = []byte(`{"state":"error","error":"encode"}`)
	}
	c := C.CString(asciiJSON(b))
	defer C.free(unsafe.Pointer(c))
	return C.navi_string(env, c)
}

func config(env *C.JNIEnv, s C.jstring) (Config, error) {
	var cfg Config
	err := json.Unmarshal([]byte(goString(env, s)), &cfg)
	return cfg, err
}

//export Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_start
func Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_start(env *C.JNIEnv, _ C.jclass, cfgJSON C.jstring) C.jstring {
	cfg, err := config(env, cfgJSON)
	if err == nil {
		err = node.Start(cfg)
	}
	st := node.Status()
	if err != nil && st.Error == "" {
		st.State, st.Error = StateError, err.Error()
	}
	return jstring(env, st)
}

//export Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_status
func Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_status(env *C.JNIEnv, _ C.jclass) C.jstring {
	return jstring(env, node.Status())
}

//export Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_await
func Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_await(env *C.JNIEnv, _ C.jclass, after C.jlong, timeoutMs C.jlong) C.jstring {
	return jstring(env, node.Await(uint64(after), time.Duration(timeoutMs)*time.Millisecond))
}

//export Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_proxy
func Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_proxy(env *C.JNIEnv, _ C.jclass) C.jstring {
	return jstring(env, node.Proxy())
}

//export Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_stop
func Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_stop(env *C.JNIEnv, _ C.jclass) {
	node.Stop()
}

//export Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_network
func Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_network(env *C.JNIEnv, _ C.jclass, ifName C.jstring) {
	name := goString(env, ifName)
	defaultIf.Store(name)
	netmon.UpdateLastKnownDefaultRouteInterface(name)
	node.NetworkChanged()
}

//export Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_logout
func Java_ch_pburkhalter_navitv_plugin_tailscale_TailnetNative_logout(env *C.JNIEnv, _ C.jclass, cfgJSON C.jstring) C.jstring {
	cfg, err := config(env, cfgJSON)
	if err == nil {
		err = node.Logout(cfg)
	}
	st := node.Status()
	if err != nil {
		st.Error = err.Error()
	}
	return jstring(env, st)
}

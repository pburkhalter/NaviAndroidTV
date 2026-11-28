# The Go library calls nothing in Java, but JNI binds its exports by name: keep TailnetNative's class and methods as
# they are (the app repackages every other class).
-keep class ch.pburkhalter.navitv.plugin.tailscale.TailnetNative {
    native <methods>;
}

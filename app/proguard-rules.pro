# Single-app launcher without reflection; R8 defaults are enough.
-allowaccessmodification
-repackageclasses ''

# Strip Kotlin intrinsics checks that may remain in the stdlib.
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void check*(...);
}

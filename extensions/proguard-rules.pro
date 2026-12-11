-dontobfuscate
-dontoptimize
-keepattributes *
-dontwarn app.morphe.extension.**

# Only ship our add-on extension classes in watchlater.mpe; official Morphe extension
# classes live inside the main Morphe Patches bundle and are compiled via compileOnly stubs.
-keep class app.watchlater.morphe.extension.** {
    *;
}

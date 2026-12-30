# Keep readable stack traces for release crash diagnostics.
-keepattributes SourceFile,LineNumberTable

# Keep Android entrypoints referenced by the manifest / system.
-keep class dev.rhineix.nexscope.MainActivity { *; }
-keep class dev.rhineix.nexscope.OverlayService { *; }

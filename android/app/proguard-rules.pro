# Shizuku starts the rish user service by class name in its own process (ShizukuBridge.serviceArgs).
-keep class app.airplanemodecode.module.phone.ShellService { <init>(...); }

# Offline Model: ML Kit finds its parts through a registrar named in the manifest, which it makes by
# name with its no-argument constructor. The library that does this (firebase-components 16.1.0, the
# version ML Kit depends on) keeps the registrar's class and not its constructor, and R8 in full mode
# then removes the constructor as unused. ML Kit logs "Invalid component registrar" and carries on with
# no parts at all, so every call into it fails with a bare NullPointerException.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# Offline Model reads these two classes' constants by name, to learn which sizes and stages of model
# the library knows (Nano.Which): R8 would inline them away.
-keep class com.google.mlkit.genai.prompt.ModelPreference { *; }
-keep class com.google.mlkit.genai.prompt.ModelReleaseStage { *; }

# Shizuku starts the rish user service by class name in its own process (ShizukuBridge.serviceArgs).
-keep class app.cinder.module.phone.ShellService { <init>(...); }

# Offline Model: after R8, every call into ML Kit's GenAI Prompt API failed with a bare
# NullPointerException (seen on a Pixel 10 Pro; the same build without R8 works). Its own rules keep
# only its protobuf fields. Until the one thing R8 breaks is pinned down, its classes are kept whole.
-keep class com.google.mlkit.genai.** { *; }
-keep class com.google.android.gms.internal.mlkit_genai_prompt.** { *; }

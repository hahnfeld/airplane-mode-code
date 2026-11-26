# Shizuku starts the rish user service by class name in its own process (ShizukuBridge.serviceArgs).
-keep class app.cinder.module.phone.ShellService { <init>(...); }

# Offline Model: KNOWN BROKEN under R8. In a minified build every call into ML Kit's GenAI Prompt API
# fails with a bare NullPointerException (Pixel 10 Pro); the same build without R8 works. Keeping
# com.google.mlkit.genai.** and its internal package whole did not fix it, so the cause is elsewhere.
# Until it's found, build with cinder.minify=false in local.properties to use the module.

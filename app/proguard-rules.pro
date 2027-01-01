# El código nativo llama a onProgress por nombre.
-keep class com.comcinco.callscribe.engine.Native { *; }
-keepclassmembers class * implements com.comcinco.callscribe.engine.ProgressListener { boolean onProgress(float); }
-keep interface com.comcinco.callscribe.engine.ProgressListener { *; }

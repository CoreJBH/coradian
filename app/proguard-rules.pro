# Coradian has no reflection-based models; R8 needs only the rules for the two
# native bridges and the streaming callback the native code calls back into.
#
# The JNI symbol names are built from the class name at build time
# (Java_com_corejbh_coradian_ai_LlamaBridge_nativeLoad), so a renamed class or a
# stripped method means the library cannot find its function. These keep names
# exactly as written.

-keep class com.corejbh.coradian.ai.LlamaBridge { *; }
-keep class com.corejbh.coradian.ai.WhisperBridge { *; }
-keep class com.corejbh.coradian.ai.NativeLoader { *; }
-keep interface com.corejbh.coradian.ai.LlamaBridge$TokenSink { *; }

# The Kotlin names of the five tools are part of the agent's prompt; they are
# string literals, so they are already safe, but the call model is kept whole so
# an obfuscated build cannot change how a tool result reads.
-keep class com.corejbh.coradian.ai.ToolCall { *; }

# Strip the source file names that Kotlin metadata would otherwise carry into
# stack traces of a release crash.
-renamesourcefileattribute SourceFile

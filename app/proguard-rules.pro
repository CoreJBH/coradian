# Coradian keeps no reflection-based models; R8 has nothing to keep beyond the
# Compose runtime, which ships its own consumer rules. This file exists so the
# release build has an explicit, reviewable policy rather than none.

# Strip the source file names that Kotlin metadata would otherwise carry into
# stack traces of a release crash.
-renamesourcefileattribute SourceFile

# Knowly release rules. Add keep rules only with evidence from a release build.
#
# R8 full-mode audit (Track AF, 2026-12-28): AGP 9.5.3 runs R8 in
# full mode by default and nothing in gradle.properties or the build
# files opts out (no android.enableR8.fullMode=false, no
# -dontoptimize/-dontshrink/-dontobfuscate anywhere). A clean
# assembleRelease produced a single classes.dex (6,386 mapped
# classes), no missing_rules.txt (no unresolved class references),
# and configuration.txt shows only the default optimize rules plus
# library consumer rules — the six bare -keep rules are AGP's own
# licensing-service keeps, not ours. Full mode's assumptions hold
# here: no reflection by class name, no ServiceLoader, no JNI
# registration by name (the only native libs are AndroidX/DataStore
# internals with their own consumer rules). Re-audit if any of those
# appear; do not add broad keeps to silence a future warning.
#
# Room, Hilt, Compose, Navigation 3, DataStore, and kotlinx.serialization
# all ship consumer R8 rules, so no library keep rules are duplicated
# here. The app itself uses no reflection by class name (verified by
# grep for Class.forName / kotlin.reflect, 2026-12-20); Room's
# KnowlyDatabase::class.java reference is a compile-time class literal
# that R8 rewrites safely.
#
# Keep source/line info so a release crash report is retraceable with
# the mapping file archived per release (docs/RELEASING.md). Class and
# member names are still obfuscated.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

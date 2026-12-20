# Knowly release rules. Add keep rules only with evidence from a release build.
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

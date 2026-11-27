# ML Kit (offline translation) creates its parts by name, through reflection. Its own rule keeps these
# classes but not their empty constructors, and R8 removed them: in release builds the offline pack could
# never be downloaded or used ("ما گدرت أنزّل الحزمة" even online; no translation at all without internet).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

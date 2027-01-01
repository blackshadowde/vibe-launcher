# The engine finds these by name.
-keep class com.blackshadowde.foldo.engine.Native { *; }

# Libraries that look for their parts by name.
-keep class com.jcraft.jsch.** { *; }
-keep class jcifs.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-dontwarn org.slf4j.**
-dontwarn javax.servlet.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.newsclub.**
-dontwarn com.sun.jna.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# The messages between the devices are read and written by reflection.
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class dev.bluehouse.bada.** { *; }

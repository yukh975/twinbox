# jcifs-ng берёт у своего new BouncyCastleProvider() MD4 (NTLM) и AESCMAC
# (подпись SMB3), а тот подключает алгоритмы по именам классов (…$Mappings,
# …$Digest, …$AESCMAC) — без keep R8 их вырезает: «no such algorithm: MD4»,
# а без AESCMAC вход в шару на SMB3 падает с «Session setup failed».
# Имя склеивается из AES.class.getName() + "$AESCMAC": переименованный внешний
# класс даёт «l5.a$AESCMAC» — поэтому имена провайдера не трогаем целиком.
-dontwarn org.bouncycastle.**
-keepnames class org.bouncycastle.jcajce.provider.**
-keep class org.bouncycastle.jcajce.provider.digest.MD4** { *; }
-keep class org.bouncycastle.jcajce.provider.symmetric.AES$Mappings { *; }
-keep class org.bouncycastle.jcajce.provider.symmetric.AES$AESCMAC { *; }
-dontwarn javax.naming.**
-dontwarn org.slf4j.**
-keep class jcifs.** { *; }
-keepclassmembers class jcifs.** { *; }
-dontwarn jcifs.**
-keep class * implements jcifs.Configurable { *; }

# LibVLC JNI resolves Java classes, callbacks and fields by name.
-keep class org.videolan.libvlc.** { *; }

# SFTP algorithms and FTP directory parsers are loaded by name.
-keep class com.jcraft.jsch.** { *; }
-keep class org.apache.commons.net.ftp.parser.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn com.jcraft.jzlib.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.apache.commons.logging.**
-dontwarn org.bouncycastle.pqc.**

# R8 fails when shipped code refers to a class that is neither in the app nor in Android. To
# silence one, name that class and say why it is never needed: a wildcard also hides the next one.
# Libraries bring a few such rules of their own (OkHttp for its optional TLS providers).
-keep class androidx.lifecycle.** { *; }
-keep class okhttp3.Headers { *; }
#-keep class androidx.core.view.accessibility.AccessibilityManagerCompat$TouchExplorationStateChangeListenerWrapper { *; }
-keep class androidx.core.app.CoreComponentFactory { *; }
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase {
    void <init>();
}
# AppCompat instantiates the theme's viewInflaterClass by name (frostwire/frostwire#1708)
-keep class com.frostwire.android.gui.views.FrostWireViewInflater { public <init>(); }

-keep class javax.inject.* {
    void <init>();
}

# jlibtorrent: its keep rules ship in the jlibtorrent-android AAR (proguard.txt)

# JNI libraries bind to these class and method names
-keep class com.frostwire.android.core.IceBridgeNative { *; }
-keep class com.frostwire.android.core.TellurideNative { *; }

# coil3 - PlatformContext is not needed at runtime
-dontwarn coil3.PlatformContext

# GMS
-keep public class com.google.android.gms.** { public protected *; }

# keep all constructors
-keep class * {
    <init>(...);
}

-keep public class * implements androidx.versionedparcelable.VersionedParcelable {
  <init>();
}

# to keep all the names and avoid code mangling
-keepnames class ** {*;}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-dontobfuscate
#-optimizations !code/simplification/arithmetic,!code/simplification/cast,!field/*,!class/merging/*,!code/allocation/variable

# Netty's adaptive allocator looks up this Android fence fallback by MethodHandle.
# Keep the real method and volatile updater targets, not just their names.
-keepclassmembers class io.netty.util.concurrent.ConcurrentSkipListIntObjMultimap {
    private static void acquireFenceFallback();
    volatile *** head;
}
-keepclassmembers class io.netty.util.concurrent.ConcurrentSkipListIntObjMultimap$Node {
    volatile *** val;
    volatile *** next;
}
-keepclassmembers class io.netty.util.concurrent.ConcurrentSkipListIntObjMultimap$Index {
    volatile *** right;
}

# Netty 4.2.19 reads -XX:MaxDirectMemorySize through java.lang.management, which Android
# doesn't have. PlatformDependent calls RuntimeJvmArgs only when !isAndroid(), and the method
# catches Throwable anyway, so the reference is never resolved on Android.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean

# Netty (rUDP transport) references optional codecs it never loads on Android
# (brotli/zstd/lz4/lzma, tcnative, log facades).
# Rules below are the -dontwarn set R8 generates for those references.
-dontwarn com.aayushatharva.brotli4j.Brotli4jLoader
-dontwarn com.aayushatharva.brotli4j.decoder.DecoderJNI$Status
-dontwarn com.aayushatharva.brotli4j.decoder.DecoderJNI$Wrapper
-dontwarn com.aayushatharva.brotli4j.encoder.BrotliEncoderChannel
-dontwarn com.aayushatharva.brotli4j.encoder.Encoder$Mode
-dontwarn com.aayushatharva.brotli4j.encoder.Encoder$Parameters
-dontwarn com.github.luben.zstd.Zstd
-dontwarn com.github.luben.zstd.ZstdInputStreamNoFinalizer
-dontwarn com.github.luben.zstd.util.Native
-dontwarn com.jcraft.jzlib.Deflater
-dontwarn com.jcraft.jzlib.Inflater
-dontwarn com.jcraft.jzlib.JZlib$WrapperType
-dontwarn com.jcraft.jzlib.JZlib
-dontwarn com.ning.compress.BufferRecycler
-dontwarn com.ning.compress.lzf.ChunkDecoder
-dontwarn com.ning.compress.lzf.ChunkEncoder
-dontwarn com.ning.compress.lzf.LZFChunk
-dontwarn com.ning.compress.lzf.LZFEncoder
-dontwarn com.ning.compress.lzf.util.ChunkDecoderFactory
-dontwarn com.ning.compress.lzf.util.ChunkEncoderFactory
-dontwarn com.oracle.svm.core.annotate.TargetClass
-dontwarn io.netty.internal.tcnative.AsyncSSLPrivateKeyMethod
-dontwarn io.netty.internal.tcnative.AsyncTask
-dontwarn io.netty.internal.tcnative.Buffer
-dontwarn io.netty.internal.tcnative.CertificateCallback
-dontwarn io.netty.internal.tcnative.CertificateCompressionAlgo
-dontwarn io.netty.internal.tcnative.CertificateVerifier
-dontwarn io.netty.internal.tcnative.Library
-dontwarn io.netty.internal.tcnative.ResultCallback
-dontwarn io.netty.internal.tcnative.SSL
-dontwarn io.netty.internal.tcnative.SSLContext
-dontwarn io.netty.internal.tcnative.SSLCredential
-dontwarn io.netty.internal.tcnative.SSLPrivateKeyMethod
-dontwarn io.netty.internal.tcnative.SSLSession
-dontwarn io.netty.internal.tcnative.SSLSessionCache
-dontwarn io.netty.internal.tcnative.SessionTicketKey
-dontwarn io.netty.internal.tcnative.SniHostNameMatcher
-dontwarn io.netty.pkitesting.CertificateBuilder$Algorithm
-dontwarn io.netty.pkitesting.CertificateBuilder
-dontwarn io.netty.pkitesting.X509Bundle
-dontwarn javax.naming.NamingException
-dontwarn javax.naming.directory.DirContext
-dontwarn javax.naming.directory.InitialDirContext
-dontwarn javax.naming.ldap.LdapName
-dontwarn javax.naming.ldap.Rdn
-dontwarn lzma.sdk.ICodeProgress
-dontwarn lzma.sdk.lzma.Encoder
-dontwarn net.jpountz.lz4.LZ4Compressor
-dontwarn net.jpountz.lz4.LZ4Exception
-dontwarn net.jpountz.lz4.LZ4Factory
-dontwarn net.jpountz.lz4.LZ4SafeDecompressor
-dontwarn net.jpountz.xxhash.XXHash32
-dontwarn net.jpountz.xxhash.XXHashFactory
-dontwarn org.apache.log4j.Level
-dontwarn org.apache.log4j.Logger
-dontwarn org.apache.log4j.Priority
-dontwarn org.apache.logging.log4j.Level
-dontwarn org.apache.logging.log4j.LogManager
-dontwarn org.apache.logging.log4j.Logger
-dontwarn org.apache.logging.log4j.message.MessageFactory
-dontwarn org.apache.logging.log4j.spi.ExtendedLogger
-dontwarn org.apache.logging.log4j.spi.ExtendedLoggerWrapper
-dontwarn org.osgi.annotation.bundle.Export
-dontwarn org.slf4j.ILoggerFactory
-dontwarn org.slf4j.Logger
-dontwarn org.slf4j.LoggerFactory
-dontwarn org.slf4j.Marker
-dontwarn org.slf4j.helpers.FormattingTuple
-dontwarn org.slf4j.helpers.MessageFormatter
-dontwarn org.slf4j.helpers.NOPLoggerFactory
-dontwarn org.slf4j.spi.LocationAwareLogger
-dontwarn reactor.blockhound.integration.BlockHoundIntegration
-dontwarn jdk.jfr.Category
-dontwarn jdk.jfr.DataAmount
-dontwarn jdk.jfr.Description
-dontwarn jdk.jfr.Enabled
-dontwarn jdk.jfr.Event
-dontwarn jdk.jfr.FlightRecorder
-dontwarn jdk.jfr.Label
-dontwarn jdk.jfr.MemoryAddress
-dontwarn jdk.jfr.Name

# Netty 4.2.21 adds a Java 24+ cleaner (java.lang.foreign), a ProcessHandle pid lookup and
# JFR allocator events. Netty selects them only on JDKs that have them (PlatformDependent
# reports Android as Java 8 and skips them), so the references are never resolved on Android.
-dontwarn java.lang.Module
-dontwarn java.lang.ProcessHandle
-dontwarn java.lang.foreign.**
-dontwarn jdk.jfr.FlightRecorderListener
-dontwarn jdk.jfr.Registered

# FrostWire's embedded I2P router (net.i2p router, core, streaming, SAM). The router loads many
# classes by name and keeps its config in reflection-visible fields; the I2P Android app ships it
# with -dontshrink -dontobfuscate -dontoptimize, and we cannot test every code path on a device,
# so everything under net.i2p is kept as is (and what it references stays with it).
-keep class net.i2p.** { *; }
# javax.naming (LDAP name parsing in the bundled HTTP hostname verifier) does not exist on Android.
-dontwarn javax.naming.**

-keepattributes Signature,InnerClasses,EnclosingMethod
-dontwarn org.w3c.dom.**
-dontwarn javax.xml.**
-keep class com.tiebatoolbox.android.sign.worker.DailySignWorker { *; }
-keep class com.tiebatoolbox.android.experience.ExperienceForegroundService { *; }
# JCodec instantiates MP4 boxes by looking up the Header constructor at runtime.
-keep,allowobfuscation class * extends org.jcodec.containers.mp4.boxes.Box {
    <init>(org.jcodec.containers.mp4.boxes.Header);
}

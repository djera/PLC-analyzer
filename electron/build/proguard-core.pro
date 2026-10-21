# Preserve behavior first: only rename application implementation code.
-dontshrink
-dontoptimize
-dontusemixedcaseclassnames
-keeppackagenames djera.**
-keepattributes Exceptions,Signature,InnerClasses,EnclosingMethod,*Annotation*,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keep public class djera.control.Main {
    public static void main(java.lang.String[]);
}

# Fields are read by Gson/Jackson and our snapshot/path serializers by name.
-keepclassmembers class djera.** {
    <fields>;
    public *** get*();
    public boolean is*();
    public void set*(***);
    @com.fasterxml.jackson.annotation.* <methods>;
}

# Saved Session/discovery graphs must remain compatible with unobfuscated releases.
# Non-private signatures also affect implicit serialVersionUIDs on older models.
-keepnames class djera.** implements java.io.Serializable
-keepclassmembers,includedescriptorclasses class djera.** implements java.io.Serializable {
    <fields>;
    !private <methods>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    private void readObjectNoData();
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
-keep interface djera.** { *; }

-keepclassmembers enum djera.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Generated Protobuf accessors are resolved by the runtime through reflection.
-keep class djera.control.ws.protocol.** { *; }

# Framework callbacks/entry points and their annotations remain discoverable.
-keep class djera.** extends javax.websocket.Endpoint { *; }
-keep class djera.** extends javax.servlet.http.HttpServlet { *; }
-keepclasseswithmembernames,includedescriptorclasses class djera.** {
    native <methods>;
}
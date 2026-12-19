# Ashu Contacts - release shrinking rules.
# The app only uses the Contacts provider through the framework and Compose; nothing is looked up by name.

# Keep the line numbers of crashes readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Release builds drop the chatty log levels (warnings and errors stay).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

-dontwarn java.lang.invoke.StringConcatFactory

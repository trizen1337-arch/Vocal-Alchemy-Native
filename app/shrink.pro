# What the build people get leaves out (R8). Names stay as they are: the source
# is open, and a crash report has to say where it happened without a key to it.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
# Called from C++ by name.
-keep class org.paw.app.Engine { *; }

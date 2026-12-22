-keep class io.github.leonhardweiler.diffusion.ui.model.Cred { *; }
-keep class io.github.leonhardweiler.diffusion.ui.model.Cred$* { *; }

# Loaded by name: JGit transports through META-INF/services, jsch ciphers from a config string.
-keep class org.eclipse.jgit.** { *; }
-keep class com.jcraft.jsch.** { *; }

# Referenced by those two, missing on Android and never reached.
-dontwarn org.eclipse.jgit.**
-dontwarn com.jcraft.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
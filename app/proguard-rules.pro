-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod

# Componenti dichiarati nel manifest, istanziati dal framework.
-keep class com.minimalos.shell.MinimalApp { *; }
-keep class com.minimalos.shell.HomeActivity { *; }
-keep class com.minimalos.shell.DrawerActivity { *; }
-keep class com.minimalos.shell.NotificationsActivity { *; }
-keep class com.minimalos.shell.FileManagerActivity { *; }
-keep class com.minimalos.shell.SystemMonitorActivity { *; }
-keep class com.minimalos.shell.TerminalActivity { *; }
-keep class com.minimalos.shell.LockActivity { *; }
-keep class com.minimalos.shell.SettingsActivity { *; }
-keep class com.minimalos.shell.AboutActivity { *; }
-keep class com.minimalos.shell.BloatwareActivity { *; }
-keep class com.minimalos.shell.NotifListenerService { *; }
-keep class com.minimalos.shell.FileShareProvider { *; }

-dontwarn android.**

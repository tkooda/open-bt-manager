# Shizuku starts the user service by class name in its own process.
-keep class com.ionecho.openbtmanager.privileged.PrivilegedService {
    <init>(...);
}

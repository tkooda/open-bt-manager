/*
 * Small evdev wrapper for the privileged service process. Only that process (root) loads
 * this library. Errors come back as negative errno values.
 */
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/input.h>
#include <poll.h>
#include <string.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#define EVENTS_PER_READ 64

JNIEXPORT jint JNICALL
Java_com_ionecho_openbtmanager_privileged_Evdev_nativeOpen(JNIEnv *env, jclass cls, jstring path) {
    (void) cls;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p == NULL) return -ENOMEM;
    int fd = open(p, O_RDONLY | O_CLOEXEC | O_NONBLOCK);
    int err = errno;
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (fd < 0) return -err;
    /* Event times on the same clock as SystemClock.uptimeMillis. */
    int clock = CLOCK_MONOTONIC;
    ioctl(fd, EVIOCSCLOCKID, &clock);
    return fd;
}

JNIEXPORT jint JNICALL
Java_com_ionecho_openbtmanager_privileged_Evdev_nativeGrab(JNIEnv *env, jclass cls, jint fd, jboolean grab) {
    (void) env;
    (void) cls;
    return ioctl(fd, EVIOCGRAB, grab ? 1 : 0) < 0 ? -errno : 0;
}

JNIEXPORT jstring JNICALL
Java_com_ionecho_openbtmanager_privileged_Evdev_nativeName(JNIEnv *env, jclass cls, jint fd) {
    (void) cls;
    char name[256];
    memset(name, 0, sizeof(name));
    if (ioctl(fd, EVIOCGNAME(sizeof(name) - 1), name) < 0) return NULL;
    return (*env)->NewStringUTF(env, name);
}

/* bustype, vendor, product, version; NULL on error. */
JNIEXPORT jintArray JNICALL
Java_com_ionecho_openbtmanager_privileged_Evdev_nativeId(JNIEnv *env, jclass cls, jint fd) {
    (void) cls;
    struct input_id id;
    if (ioctl(fd, EVIOCGID, &id) < 0) return NULL;
    jint values[4] = {id.bustype, id.vendor, id.product, id.version};
    jintArray out = (*env)->NewIntArray(env, 4);
    if (out != NULL) (*env)->SetIntArrayRegion(env, out, 0, 4, values);
    return out;
}

/*
 * Waits up to timeoutMs for events, then reads what is there. Each event fills four longs
 * of out: time in microseconds, type, code, value. Returns the event count, 0 on timeout,
 * or a negative errno (-ENODEV once the device is gone).
 */
JNIEXPORT jint JNICALL
Java_com_ionecho_openbtmanager_privileged_Evdev_nativeRead(JNIEnv *env, jclass cls, jint fd, jlongArray out, jint timeoutMs) {
    (void) cls;
    struct pollfd pfd = {.fd = fd, .events = POLLIN};
    int ready = poll(&pfd, 1, timeoutMs);
    if (ready < 0) return errno == EINTR ? 0 : -errno;
    if (ready == 0) return 0;
    if (pfd.revents & (POLLERR | POLLHUP | POLLNVAL)) return -ENODEV;

    jsize room = (*env)->GetArrayLength(env, out) / 4;
    if (room > EVENTS_PER_READ) room = EVENTS_PER_READ;
    if (room <= 0) return -EINVAL;
    struct input_event events[EVENTS_PER_READ];
    ssize_t n = read(fd, events, sizeof(struct input_event) * (size_t) room);
    if (n < 0) return errno == EAGAIN || errno == EINTR ? 0 : -errno;
    int count = (int) (n / (ssize_t) sizeof(struct input_event));

    jlong values[EVENTS_PER_READ * 4];
    for (int i = 0; i < count; i++) {
        values[i * 4] = (jlong) events[i].input_event_sec * 1000000LL + (jlong) events[i].input_event_usec;
        values[i * 4 + 1] = events[i].type;
        values[i * 4 + 2] = events[i].code;
        values[i * 4 + 3] = events[i].value;
    }
    (*env)->SetLongArrayRegion(env, out, 0, count * 4, values);
    return count;
}

JNIEXPORT void JNICALL
Java_com_ionecho_openbtmanager_privileged_Evdev_nativeClose(JNIEnv *env, jclass cls, jint fd) {
    (void) env;
    (void) cls;
    close(fd);
}

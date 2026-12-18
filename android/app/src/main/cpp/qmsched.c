#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <errno.h>
#include <unistd.h>

/*
 * 将线程 tid 绑定到指定的 CPU 集合。
 * 返回 0 成功；失败返回 -errno（如 -EINVAL / -EPERM）。
 * 部分 ROM / cpuset 策略可能拒绝绑定，Kotlin 层会静默回退到系统默认调度。
 */
JNIEXPORT jint JNICALL
Java_com_qm_updater_util_sched_SchedulerNative_nativeSetAffinity(
        JNIEnv *env, jclass clazz, jint tid, jintArray cpus) {
    (void) clazz;
    if (cpus == NULL) return -EINVAL;
    jsize len = (*env)->GetArrayLength(env, cpus);
    if (len <= 0) return -EINVAL;
    jint *values = (*env)->GetIntArrayElements(env, cpus, NULL);
    if (values == NULL) return -ENOMEM;

    cpu_set_t set;
    CPU_ZERO(&set);
    int count = 0;
    for (jsize i = 0; i < len; i++) {
        jint cpu = values[i];
        if (cpu >= 0 && cpu < CPU_SETSIZE) {
            CPU_SET(cpu, &set);
            count++;
        }
    }
    (*env)->ReleaseIntArrayElements(env, cpus, values, JNI_ABORT);
    if (count == 0) return -EINVAL;

    int rc = sched_setaffinity((pid_t) tid, sizeof(set), &set);
    return rc == 0 ? 0 : -errno;
}
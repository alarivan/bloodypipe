// app.bloodypipe.Core: hands Java's byte arrays to Blood (`exports.blood`) and back.
#include <jni.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

extern uint64_t bloodypipe_open(void);
extern bool bloodypipe_step(uint64_t app, const uint8_t *event, size_t event_len, const uint8_t *body, size_t body_len);

// The frame of the step running on this thread.
static _Thread_local JNIEnv *t_env;
static _Thread_local jbyteArray t_out;

void bloodypipe_emit(const uint8_t *data, size_t len) {
    t_out = (*t_env)->NewByteArray(t_env, (jsize)len);
    if (t_out) (*t_env)->SetByteArrayRegion(t_env, t_out, 0, (jsize)len, (const jbyte *)data);
}

static jlong core_open(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return (jlong)bloodypipe_open();
}

static jbyteArray core_step(JNIEnv *env, jclass cls, jlong app, jbyteArray event, jbyteArray body) {
    (void)cls;
    jbyte *e = (*env)->GetByteArrayElements(env, event, NULL);
    jbyte *b = (*env)->GetByteArrayElements(env, body, NULL);
    t_env = env;
    t_out = NULL;
    if (e && b) {
        bloodypipe_step((uint64_t)app, (const uint8_t *)e, (size_t)(*env)->GetArrayLength(env, event),
                       (const uint8_t *)b, (size_t)(*env)->GetArrayLength(env, body));
    }
    if (e) (*env)->ReleaseByteArrayElements(env, event, e, JNI_ABORT);
    if (b) (*env)->ReleaseByteArrayElements(env, body, b, JNI_ABORT);
    return t_out;
}

jint bloodypipe_onload(uintptr_t vm_address) {
    JavaVM *vm = (JavaVM *)vm_address;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass core = (*env)->FindClass(env, "app/bloodypipe/Core");
    if (!core) return JNI_ERR;
    const JNINativeMethod methods[] = {
        { "open", "()J", (void *)core_open },
        { "step", "(J[B[B)[B", (void *)core_step },
    };
    return (*env)->RegisterNatives(env, core, methods, 2) == JNI_OK ? JNI_VERSION_1_6 : JNI_ERR;
}

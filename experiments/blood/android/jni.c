#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include "aggregate.h"
enum {MAX_EVENTS=1000000,BINS=24};
JNIEXPORT jint JNICALL Java_dev_observatory_experiment_BloodHistogram_aggregateNative(
    JNIEnv *env,jclass clazz,jintArray seconds,jintArray durations,jlongArray bins) {
    (void)clazz;
    if(!seconds||!durations||!bins)return -1;
    const jsize n=(*env)->GetArrayLength(env,seconds);
    if((*env)->GetArrayLength(env,durations)!=n||(*env)->GetArrayLength(env,bins)!=BINS||n<0||n>MAX_EVENTS)return -1;
    jint*s=n?malloc((size_t)n*sizeof*s):NULL;
    jint*d=n?malloc((size_t)n*sizeof*d):NULL;
    uint64_t tmp[BINS]={0};jlong result[BINS]={0};
    int32_t status=-2;
    if(n&&(!s||!d))goto done;
    if(n){
        (*env)->GetIntArrayRegion(env,seconds,0,n,s);if((*env)->ExceptionCheck(env))goto done;
        (*env)->GetIntArrayRegion(env,durations,0,n,d);if((*env)->ExceptionCheck(env))goto done;
        for(jsize i=0;i<n;i++)if(s[i]<0||s[i]>=86400||d[i]<0){status=-1;goto done;}
    }
    status=-3;
    if(blood_thread_enter()!=0)goto done;
    const int32_t rc=observatory_histogram((const uint32_t*)s,(size_t)n,(const uint32_t*)d,(size_t)n,tmp,BINS);
    const int32_t trap=blood_last_trap_code();
    blood_thread_leave();
    if(trap||rc)goto done;
    for(int i=0;i<BINS;i++)result[i]=(jlong)tmp[i];
    (*env)->SetLongArrayRegion(env,bins,0,BINS,result);
    if(!(*env)->ExceptionCheck(env))status=0;
done:
    free(s);free(d);return status;
}

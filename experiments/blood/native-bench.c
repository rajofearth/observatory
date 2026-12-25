#define _POSIX_C_SOURCE 200809L
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include <time.h>
#include <dlfcn.h>
#include <inttypes.h>
typedef int32_t (*Histogram)(const uint32_t*, size_t,const uint32_t*,size_t,uint64_t*,size_t);
static volatile uint64_t sink;
static uint64_t now_ns(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC,&t); return (uint64_t)t.tv_sec*UINT64_C(1000000000)+t.tv_nsec; }
static uint64_t checksum(const uint64_t *a) { uint64_t s=0; for(int i=0;i<24;i++)s+=(i+1)*a[i];return s; }
static int cmp(const void*a,const void*b) {uint64_t x=*(const uint64_t*)a,y=*(const uint64_t*)b;return(x>y)-(x<y);}
int main(int argc,char**argv) {
    if(argc!=4)return 2;
    size_t n=strtoul(argv[2],NULL,10);unsigned reps=strtoul(argv[3],NULL,10);
    if(!n||!reps)return 2;
    void*h=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL);if(!h){fprintf(stderr,"%s\n",dlerror());return 2;}
    Histogram aggregate=(Histogram)dlsym(h,"observatory_histogram");
    int32_t(*trap)(void)=(int32_t(*)(void))dlsym(h,"blood_last_trap_code");
    int32_t(*enter)(void)=(int32_t(*)(void))dlsym(h,"blood_thread_enter");
    void(*leave)(void)=(void(*)(void))dlsym(h,"blood_thread_leave");
    if(!aggregate||!trap||!enter||!leave||enter()!=0)return 2;
    uint32_t*s=calloc(n,sizeof*s),*d=calloc(n,sizeof*d);
    if(!s||!d)return 2;
    uint64_t a[24]={0},ref[24]={0},state=1,times[9];
    for(size_t i=0;i<n;i++){
        state=state*48271%2147483647;s[i]=state%86400;
        state=state*48271%2147483647;d[i]=state%60000;
        ref[s[i]/3600]+=d[i];
    }
    if(aggregate(s,n,d,n,a,24)||trap()||memcmp(a,ref,sizeof a))return 3;
    for(unsigned i=0;i<reps*2;i++){if(aggregate(s,n,d,n,a,24)||trap())return 3;sink=checksum(a);}
    for(unsigned j=0;j<9;j++){uint64_t start=now_ns();
        for(unsigned i=0;i<reps;i++){if(aggregate(s,n,d,n,a,24)||trap())return 3;sink=checksum(a);}
        times[j]=now_ns()-start;
    }
    qsort(times,9,sizeof times[0],cmp);
    printf("records=%zu repetitions=%u median_ns_per_pass=%.1f p90_ns_per_pass=%.1f checksum=%"PRIu64"\n",n,reps,(double)times[4]/reps,(double)times[8]/reps,sink);
    printf("totals=[");for(int i=0;i<24;i++)printf("%s%"PRIu64,i?", ":"",a[i]);printf("]\n");
    free(s);free(d);leave();dlclose(h);return 0;
}

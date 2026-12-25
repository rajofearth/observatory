# Android feasibility (verified during original experiment)

Use [official Android NDK r30](https://developer.android.com/ndk/downloads), 30.0.16248370. Linux archive https://dl.google.com/android/repository/android-ndk-r30-linux.zip, 738,633,529 bytes; published SHA-1 `5107f898313790e449e87eee2183d9a20602dee9`, verified before extraction. NDK Clang 21.0.0. Original scratch NDK and binaries were lost after reset; no current binary or raw ELF log is claimed.

Actual ARM64 ELF64 dynamic libraries linked:

| Library | Android API note | Bytes | Dependencies |
|---|---:|---:|---|
| libobservatory_blood.so | 28 | 64,072 | libc.so, libdl.so |
| libobservatory_blood_jni.so | 30 | 7,280 | libobservatory_blood.so, libc.so, libdl.so |

Observed SHA-256 before reset: Blood `f67910b94e06925c4707c912882db1052c852c157821f947f509fd541533ebba` and JNI `986c3d3d708cbe0c0b9e2b1bf99f648e1cd1f3e30417b4510e162f3ca643f5c4`. Both correct SONAME, 16 KiB segment alignment, GNU_RELRO, nonexecutable GNU_STACK, no glibc dependencies; exact exported histogram, blood_thread_enter/leave, blood_last_trap_code and Java_dev_observatory_experiment_BloodHistogram_aggregateNative functions. Blood requested API30 but normalized to API28; JNI explicitly API30. The compiler explicitly rejects x86_64 Android, so x86 guest cannot run it. **No Android runtime execution or app deployment occurred.**

```sh
ANDROID_NDK_HOME=/path/to/android-ndk-r30 BLOOD=/path/to/blood OUT_DIR=/scratch/output ./build-cross.sh
# Host JNI: uses isolated VM-neutral official NDK JNI header only, not the Android sysroot.
ANDROID_NDK_HOME=/path/to/android-ndk-r30 BLOOD=/path/to/blood BLOOD_CC=/path/to/host-clang ECJ_JAR=/optional/ecj.jar ./run-host-jni.sh > host-jni.txt
python3 verify-jni-results.py host-jni.txt
```

The Java test-only bridge owns copy-in arrays, validates shape/range, checks native trap code separately from return status, registers/releases foreign thread state, and publishes output only on successful call. Avoid retaining foreign pointers. Bound maximum 1m events. Explicit native availability means Java fallback isn't counted as native pass. Caller must not mutate arrays concurrently.

Future instrumentation-only ARM64/API30 app package contains these two .so files under lib/arm64-v8a and test Java classes. Smoke native + empty/malformed inputs; compare all bins; 3 process trials at 1k/100k/1m; measure complete conversion+JNI+result and RSS/CPU, not just native math. Do not install in live collector, or use for authentication, TLS, crypto, services or data storage. Real on-device benchmarking remains necessary.

See parent README for observed results; the conservative copied JNI path loses even on desktop. Retain Java.

# Blood experiment for Observatory (recovered checkpoint)

**Production recommendation: Java.** Isolated synthetic analytics only; no real phone data, credentials, APK or production code changes.

An unexpected cloud executor reset destroyed the original local source, binary artifacts and raw per-trial logs. This source is reconstructed from the executed tool commands and the numeric results below are preserved from previously observed tool output, not re-measured or invented. Reconstructed source has not been rerun against Blood since the reset. Charts recreated from the verified summary; raw logs unavailable.

## Verified before reset

- Official Blood v0.0.23 Linux x86-64 release archive (134,322,005 bytes), published SHA-256 `22bc7b4896607dfc0d69dab91db54416b94367b81646e77d12054f682866ec9a` verified. Compiler reported `blood 0.0.23 (#304e45c1, store vintage #ce5d0f30)`. Scratch-only Debian clang 19.1.7 extraction, Java HotSpot 21.0.13.1, Linux x64 AMD EPYC 7763. MIT Blood language pre-alpha.
- `blood check`, three VM tests, three optimized native tests, and lint zero findings passed. Native Linux ELF shared library ~112,664 bytes. C ABI signature verified in generated header. All 24 hourly bins matched across 18 process trials in the final interleaved comparison.
- [Blood repo](https://github.com/anomalyco/blood) and pinned documentation: [targets](https://github.com/anomalyco/blood/blob/v0.0.23/docs/targets.md), [FFI](https://github.com/anomalyco/blood/blob/v0.0.23/docs/guide/ffi.md), [release](https://github.com/anomalyco/blood/releases/tag/v0.0.23). No backward compatibility promised in pre-alpha; ownership checker has known gaps; crypto and TLS unaudited. Do not use for production encryption, network or storage.
- The requested Coffee native language could not be uniquely identified. Public CoffeeScript compiles JS and isn't a substitute; skipped.

## Benchmarks (observed)

| Events | Java (ms) | Blood C ABI (ms) | Ratio Java/Blood |
|---:|---:|---:|---:|
| 1,000 | 0.002815 | 0.001691 | 1.66× |
| 100,000 | 0.291233 | 0.161919 | 1.80× |
| 1,000,000 | 2.698472 | 1.597496 | 1.69× |

Three processes/engine and workload; deterministic Park–Miller event times and durations, preallocated input arrays, 24 hourly bins. 2× repetition warmup, nine timing batches, alternating engine order, median-of-process-medians. C ABI, trap check and checksum included, but no Java JNI or Android APIs. Thread registration outside timing. Checksum exact at all sizes: 356212454, 37428502308, 375003736736. Desktop shared host, not a phone, app speed, memory or battery measure.

A second iteration cross-linked actual Android ARM64 libraries and benchmarked the JNI roundtrip on desktop. **The copy-in JNI path was slower than Java.**

| Events | Java (ms) | JNI Blood (ms) | Ratio JNI/Java |
|---:|---:|---:|---:|
| 1,000 | 0.003932 | 0.005675 | 1.44× slower |
| 100,000 | 0.332021 | 0.461691 | 1.39× slower |
| 1,000,000 | 3.319047 | 4.903884 | 1.48× slower |

Fresh-build repeat JNI/Java ratios: 1.26×, 1.43×, 1.57×. All 24 bins matched in all runs; fallback, actual native smoke, empty input, invalid-input checks passed. Five-times warmup, 9 timed batches per process with validation, allocation/copy, trap checks, checksum. Conservative wrapper validates at the Java and native boundary. Each test has its own Java baseline. Not ART. A future zero-copy bridge may help if source data already arrives in direct native buffers, but converting Java/SQLite/JSON to contiguous data must count. Keep Java and improve actual hot paths, e.g. reuse Calendar per aggregation rather than allocating it per event, test timezone/DST, avoid repeated JSON decode, sort or decryption.

## Reproduce

Install pinned official Blood v0.0.23 archive after checksum verification; use clang>=16 (tested 19.1.7), host C compiler, Java compiler or ECJ.
```sh
BLOOD=/path/to/blood BLOOD_CC=/path/to/clang ECJ_JAR=/optional/ecj.jar ./run-comparison.sh > comparison.txt
python3 verify-results.py comparison.txt
```
See `android/README.md` for ARM64 Android cross-link, JVM JNI harness and on-device test protocol.

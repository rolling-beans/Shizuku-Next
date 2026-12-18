# Stock Shizuku-Next sweep comparison

The test branch starts at [207ca84](https://github.com/rushiranpise/Shizuku-Next/commit/207ca8440458cb6d567c91d8ebf51ba40a279583). It only adds the test and its GitHub Actions workflow. The two builds use the original server at 42e7e49 and 207ca84. The workflow checks both source trees before assembling the respective debug APKs.

## Scope of the test

The job starts a disposable x86_64 Android 17 emulator, installs a synthetic package declaring the client API permission, then loads each server APK on the class path of a separate test process. No manager APK is installed. No real Shizuku service is made available.

The harness exercises the stock three-argument `sendBinderToClient` method used during initial delivery and after unlock. It supplies one actual PackageInfo and a plain Binder. The provider verifies a non-null live binder from the expected parcelable. The test records the process state, provider receipt and process starts. A controlled client process exits itself after launch so that PackageManager still reports stopped=false.

| Case | Expected observation |
|---|---|
| Parent, absent process | The provider starts and receives a binder |
| 207ca84, absent process | The filter skips the client and no process starts |
| 207ca84, live provider process | Delivery succeeds in the same process |
| 207ca84, secondary process only | A live UID can cause the absent provider process to start |

The final case characterizes a limitation. An improvement to that behaviour should change the expected observation. The harness covers one delivery pass. Full device boot, real API authorization, observer-driven late delivery and service restart need separate checks.

The workflow uses an ephemeral emulator and an ephemeral fixture signing key. It has read-only repository permissions and no release step. The fixture and test scripts are for isolated CI only.

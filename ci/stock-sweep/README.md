# Stock Shizuku-Next sweep comparison

The test branch starts at [207ca84](https://github.com/rushiranpise/Shizuku-Next/commit/207ca8440458cb6d567c91d8ebf51ba40a279583). It only adds the test and its GitHub Actions workflow. The two builds use the original server at 42e7e49 and 207ca84. The workflow checks both source trees before assembling the respective debug APKs.

## Scope of the test

The job starts a disposable x86_64 Android 17 emulator, installs a synthetic package declaring the client API permission, then loads each server APK on the class path of a separate test process. These four comparisons use no running Shizuku server. A separate lifecycle check then installs the manager on the emulator and starts its stock server.

The harness exercises the stock three-argument `sendBinderToClient` method used during initial delivery and after unlock. It supplies one actual PackageInfo and a plain Binder. The provider verifies a non-null live binder from the expected parcelable. The test records the process state, provider receipt and process starts. Between scenarios a running fixture is reset on the isolated emulator. It is then launched normally and exits itself so that PackageManager still reports stopped=false.

| Case | Expected observation |
|---|---|
| Parent, absent process | The provider starts and receives a binder |
| 207ca84, absent process | The filter skips the client and no process starts |
| 207ca84, live provider process | Delivery succeeds in the same process |
| 207ca84, secondary process only | A live UID can cause the absent provider process to start |

The final case characterizes a limitation. An improvement to that behaviour should change the expected observation. The final lifecycle check runs the installed stock server using its native starter, verifies no client starts during the full sweep and checks Binder receipt on the first normal client launch. Full device boot, API authorization and service restart need separate checks.

The workflow uses an ephemeral emulator and an ephemeral fixture signing key. It has read-only repository permissions and no release step. The fixture and test scripts are for isolated CI only.

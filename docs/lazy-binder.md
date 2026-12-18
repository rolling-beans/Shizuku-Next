# Selective lazy Binder delivery

This experimental branch starts at [v14.0.46-next](https://github.com/rushiranpise/Shizuku-Next/tree/685a804ec62cc8521a17f5cb2017bf39643baacc). It targets the case where a startup or unlock pass asks Android for a client's Shizuku provider and thereby creates the client process.

The fork's newer master already includes [207ca84](https://github.com/rushiranpise/Shizuku-Next/commit/207ca8440458cb6d567c91d8ebf51ba40a279583), which filters the startup and unlock passes by package process state. On API 26+ the hidden-compat 4.4.0 implementation checks the UID. A different process of that UID can be running. Lookup errors can also lead to delivery through the fallback. The experiment adds an independent check at delivery time, including observer calls. Both changes can coexist. For unselected packages the release branch keeps release behaviour and a merge onto master keeps master's filter.

## Build and scope

With JDK 21, the Android SDK and the pinned API submodule, run from the project root.

```sh
git submodule update --init --recursive
./gradlew :server:testDebugUnitTest
./gradlew -PlazyBinderPackages=org.example.one,org.example.two \
    :server:testDebugUnitTest :manager:assembleDebug
```

Omit the property for the default build. The list is empty by default. Supply exact, comma-separated application IDs without spaces. The property is a build-time setting. It is embedded in the resulting APK and can appear in build logs. Use synthetic values in public CI. No settings UI or persistent client preference is added.

The experiment applies only to Android 13+ and user 0. The runtime manager package is excluded. It targets ordinary app UIDs 10000–19999. A selected package outside that UID range for user 0 will be skipped. Other users keep their current delivery behaviour. The patch does not change grants, provider enablement, WorkManager or the manager's retry logic.

## Delivery rules

1. A selected delivery requires a confirmed unlocked user, a client requesting the Shizuku API permission and an enabled, exported provider belonging to that package with authority `<package>.shizuku`.
2. Read the framework process list without acquiring a provider. Require the exact provider process name, full UID, membership in the process package list and a positive PID. Observer constraints must also match when present. Unknown or absent state skips the delivery. There is no eager fallback.
3. Only a verified target can reach the temporary power allowlist. Check the target again after that IPC. A mismatch prevents acquisition. The allowlist may already have been granted if the process died during the call.
4. The existing provider call reports success when it receives a non-null reply. Remember this per package and process for the server lifetime. A process death invalidates the record. Parallel callbacks share an in-flight guard, and a failed send can be attempted again. No lock is held over IPC.
5. The existing UID and foreground events remain available. On platforms delivering `onProcessStarted`, the worker checks the selected PID after 250 ms, with one additional attempt 1 s later on failure. This handles early UID callbacks before attachment without relying on the original seen-UID list. No periodic task runs. Each attempt is scoped to the original UID and PID.

## Validation

The JVM suite exercises synthetic client records, exact package matching, user and manager isolation, declared authorities, a separate provider process, shared UIDs, missing metadata, concurrent calls, process changes, failures and server restart. It does not exercise Android IPC. The branch workflow checks both Gradle configurations, assembles a debug APK with example packages and verifies its signature. It does not publish an APK or use release signing secrets.

A device test should record the initial process state, server start mode, boot/unlock times and the package's first process start reason. Use one selected client and one control. Verify that a client with no process gets no cold start attributed to its ShizukuProvider during the sweep. Start the selected client normally and exercise an operation requiring Shizuku. Check the manager and control independently. Repeat with a client already alive at service restart and across user unlock, then after client death and a new PID. Test shared UID and distinct provider processes separately. Check scheduled work independently of Binder delivery.

## Limits and rollback

- The final process check and provider acquisition are separate Binder calls. The target can die between them. Absolute prevention of a cold start requires a different framework or client contract.
- Android can restrict process visibility, particularly for a server started via ADB. A hidden or slow process may miss delivery until another event. The process-start callback depends on the platform. A provider in a separate process must have started by another route.
- The process list can include cached clients. Contacting one can unfreeze it. An unrelated job, service or broadcast can still start a package.
- Build again without the property to omit the experiment. A local debug APK will generally have a different signing identity from an installed release. Do not assume it can update that installation in place.

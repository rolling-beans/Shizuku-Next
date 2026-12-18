"""Integration check for a disposable API 37 emulator in GitHub Actions."""
import os
import subprocess as sp
import time

assert os.environ.get("GITHUB_ACTIONS") == "true"
serial = "emulator-5554"
pkg = "org.example.sweep"


def adb(*args, check=True):
    return sp.run(["adb", "-s", serial, *args], check=check, stdout=sp.PIPE,
                  text=True, timeout=40).stdout.strip()


def sh(*args, check=True):
    return adb("shell", *args, check=check)


def pid(suffix=""):
    return sh("pidof", pkg + suffix, check=False)


def start(component="Main", exit_after=False):
    args = ["am", "start", "-n", pkg + "/." + component]
    if exit_after:
        args += ["--ez", "exit", "true"]
    print(sh(*args), flush=True)
    time.sleep(2)


def cold():
    start(exit_after=True)
    assert not pid() and not pid(":other"), "fixture was still running"
    user = next(s for s in sh("dumpsys", "package", pkg).splitlines() if "User 0: ceData" in s)
    assert "stopped=false" in user and "notLaunched=false" in user, user


def sweep(label, apk, expect_gate, expect_delivery):
    before = pid()
    adb("logcat", "-b", "events", "-b", "main", "-c")
    line = "CLASSPATH=/data/local/tmp/" + apk + ".apk:/data/local/tmp/client.apk"
    result = sh(line, "app_process", "/system/bin", "org.example.sweep.Sweep")
    time.sleep(1)
    after = pid()
    received = "received live binder" in adb("logcat", "-d", "-s", "SweepFixture:I")
    print(label, "before", before or "absent", "after", after or "absent",
          "received", received, result, flush=True)
    starts = [s for s in adb("logcat", "-d", "-b", "events", "-s", "am_proc_start:I").splitlines()
              if pkg in s]
    print(starts, flush=True)
    assert "sweep completed" in result
    assert "stockGate=" + expect_gate in result
    assert received == expect_delivery
    assert bool(after) == expect_delivery
    if before:
        assert before == after
    else:
        provider_starts = [s for s in starts if ",content provider," in s and "sweep.Receiver" in s]
        assert bool(provider_starts) == expect_delivery, starts


assert sh("getprop", "ro.kernel.qemu") == "1"
assert sh("getprop", "ro.build.version.sdk") == "37"
print(adb("root"))
adb("wait-for-device")
print("emulator uid", sh("id", "-u"))
assert sh("id", "-u") == "0"
print(adb("install", "-r", "out/client.apk"))
for name in ("before", "after", "client"):
    adb("push", "out/" + name + ".apk", "/data/local/tmp/" + name + ".apk")
sh("chmod 444 /data/local/tmp/before.apk /data/local/tmp/after.apk /data/local/tmp/client.apk")
cold()
sweep("parent/cold", "before", "absent", True)
cold()
sweep("207ca84/cold", "after", "false", False)
start()
assert pid()
sweep("207ca84/live", "after", "true", True)
cold()
start("Secondary")
assert pid(":other") and not pid()
sweep("207ca84/secondary-only", "after", "true", True)
print("A/B complete. Secondary-only is a measured limitation.", flush=True)

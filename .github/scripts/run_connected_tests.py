"""Run a complete emulator lane, recovering once from proven window-focus failures."""

import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

from verify_instrumentation import case_is_skipped, is_assumption_failure


MODULE_TASKS = {
    ":database:connectedDebugAndroidTest": "modules/database",
    ":local:connectedDebugAndroidTest": "modules/local",
    ":playback:runtime:connectedDebugAndroidTest": "modules/playback/runtime",
}
GRADLE_FLAGS = [
    "-Pandroid.testInstrumentationRunnerArguments.notAnnotation=moe.ouom.neriplayer.testing.ManualInstrumentedTest",
    "--no-daemon", "-Pkotlin.compiler.execution.strategy=in-process", "--warning-mode", "all", "--stacktrace",
]
ROOT_FOCUS_TYPE = "androidx.test.espresso.base.RootViewPicker$RootViewWithoutFocusException"
OVERLAY_CLASS = "moe.ouom.neriplayer.ui.component.overlay.OverlayWindowNavigationBarPolicyTest"
COMPOSE_TIMEOUT_TYPE = "androidx.compose.ui.test.ComposeTimeoutException"
NATIVE_FOCUS_MESSAGES = {
    "java.lang.AssertionError: 原生触摸目标窗口未就绪: attached=true, shown=true, focused=false",
    "java.lang.AssertionError: 原生返回目标窗口未就绪: attached=true, shown=true, focused=false",
}
OVERLAY_SNAPSHOT = re.compile(
    r"(?P<stage>[^: ]+) failed hidden=(?P<hidden>true|false) behavior=(?P<expected>\d+): "
    r"window=\d+ attached=(?P<attached>true|false) focused=(?P<focused>true|false) "
    r"navigationVisible=(?P<navigation>true|false) statusVisible=(?P<status>true|false) "
    r"navigationBottom=(?P<bottom>\d+) imeVisible=(?P<ime>true|false) "
    r"navigationAnimations=(?P<animations>\d+) behavior=(?P<behavior>\d+)"
)


def report_directories(root: Path, modules: list[str]) -> list[Path]:
    return [root / module / suffix for module in modules for suffix in (
        "build/outputs/androidTest-results/connected", "build/reports/androidTests/connected",
    )]


def clear_reports(root: Path, modules: list[str]):
    for directory in report_directories(root, modules):
        if directory.exists():
            shutil.rmtree(directory)


def read_cases(root: Path, modules: list[str]) -> dict:
    cases = {}
    for module in modules:
        output = root / module / "build/outputs/androidTest-results/connected"
        count = 0
        for report in sorted(output.rglob("TEST-*.xml")):
            for case in ET.parse(report).iter("testcase"):
                identity = module, case.get("classname"), case.get("name")
                if not all(identity) or identity in cases:
                    raise ValueError(f"Missing or duplicate testcase identity: {identity}")
                cases[identity] = report, case
                count += 1
        if not count:
            raise ValueError(f"Missing testcase reports: {module}")
    return cases


def overlay_focus_only(report: Path, case: ET.Element, first_line: str) -> bool:
    if case.get("classname") != OVERLAY_CLASS:
        return False
    timeout = re.fullmatch(
        re.escape(COMPOSE_TIMEOUT_TYPE) + r": Condition \(([^:()]+): .+\) still not satisfied after \d+ ms",
        first_line,
    )
    if not timeout:
        return False
    filename = f"logcat-{OVERLAY_CLASS}-{case.get('name')}.txt"
    logs = [path for path in report.parent.rglob("logcat-*.txt") if path.name == filename]
    if len(logs) != 1:
        return False
    snapshots = [line.partition("OverlayWindowNavigation: ")[2]
                 for line in logs[0].read_text(encoding="utf-8").splitlines()
                 if "OverlayWindowNavigation: " in line and " failed " in line]
    if len(snapshots) != 1:
        return False
    snapshot = OVERLAY_SNAPSHOT.fullmatch(snapshots[0])
    if not snapshot:
        return False
    values = snapshot.groupdict()
    return (
        values["stage"] == timeout.group(1) and values["attached"] == "true"
        and values["focused"] == "false" and values["navigation"] != values["hidden"]
        and values["status"] == "true" and values["ime"] == "false"
        and values["animations"] == "0" and values["expected"] == values["behavior"] == "1"
        and (values["hidden"] == "false" or values["bottom"] == "0")
    )


def failures_are_focus_only(cases: dict) -> bool:
    failures = 0
    for report, case in cases.values():
        if case.find("error") is not None:
            return False
        for failure in case.findall("failure"):
            if is_assumption_failure(failure):
                continue
            failures += 1
            lines = (failure.text or "").strip().splitlines()
            first_line = lines[0] if lines else ""
            exception_type = failure.get("type", first_line.partition(":")[0])
            if exception_type == ROOT_FOCUS_TYPE:
                continue
            if exception_type == "java.lang.AssertionError" and first_line in NATIVE_FOCUS_MESSAGES:
                continue
            if exception_type == COMPOSE_TIMEOUT_TYPE and overlay_focus_only(report, case, first_line):
                continue
            return False
    return failures > 0


def archive_reports(root: Path, modules: list[str]):
    archive = root / "build/reports/emulator-host/focus-recovery-attempt-1.zip"
    archive.parent.mkdir(parents=True, exist_ok=True)
    # 首轮 XML 保存在压缩包内，避免最终路由校验重复统计同一用例
    with zipfile.ZipFile(archive, "w", compression=zipfile.ZIP_DEFLATED) as evidence:
        for directory in report_directories(root, modules):
            for path in sorted(directory.rglob("*")):
                if path.is_file():
                    evidence.write(path, path.relative_to(root).as_posix())
    print(f"Archived first focus failure evidence: {archive.relative_to(root)}", flush=True)


def _clip(text: str, limit: int) -> str:
    return text[: limit - 1] + "…" if len(text) > limit else text


def _simple_name(name: str) -> str:
    return name.rsplit(".", 1)[-1] if name else "?"


def _short_message(failure) -> str:
    lines = (failure.text or "").strip().splitlines()
    first = lines[0].strip() if lines else ""
    if not first:
        first = (failure.get("message") or "").strip()
    if not first and len(lines) > 1:
        first = lines[1].strip()
    failure_type = failure.get("type") or ""
    if not first and not failure_type:
        return ("empty failure element (no type/message/text; test process crash/kill "
                "or instrumentation interrupted suspected, check logcat artifact)")
    if failure_type and failure_type not in first:
        first = f"{_simple_name(failure_type)}: {first}" if first else _simple_name(failure_type)
    match = re.match(r"^([\w.$]+):\s+(.*)$", first)
    if match and "." in match.group(1):
        first = f"{_simple_name(match.group(1))}: {match.group(2)}"
    return _clip(first, 400)


def _escape_annotation(text: str) -> str:
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def print_failures(cases: dict):
    entries = []
    total = 0
    for (module, classname, name), (_, case) in sorted(cases.items()):
        failure = next(
            (item for item in [*case.findall("failure"), *case.findall("error")]
             if not is_assumption_failure(item)),
            None,
        )
        if failure is None:
            continue
        total += 1
        lines = (failure.text or "").strip().splitlines()
        first = lines[0].strip() if lines else ""
        message = _short_message(failure)
        head = f"{name} @{_simple_name(classname)}" + (f": {message}" if message else "")
        detail = f"{module} {classname}#{name}: {_clip(first, 300)}"
        if len(entries) < 200:
            entries.append((name, head, detail))
    if not total:
        return 0
    for _, _, detail in entries:
        print(f"FAILED {detail}", flush=True)
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        try:
            with open(summary_path, "a", encoding="utf-8") as summary:
                summary.write(f"\n### Instrumented failures ({total})\n\n")
                for _, _, detail in entries:
                    summary.write(f"- `{detail.replace('`', chr(39))}`\n")
                if total > len(entries):
                    summary.write(f"- …and {total - len(entries)} more (see test reports artifact)\n")
        except OSError:
            pass
    if total <= 10:
        for _, head, _ in entries:
            print(f"::error::{_escape_annotation(head)}", flush=True)
    else:
        for _, head, _ in entries[:9]:
            print(f"::error::{_escape_annotation(head)}", flush=True)
        rest = _clip(", ".join(name for name, _, _ in entries[9:]), 170)
        print(f"::error::+{total - 9} more failures: {_escape_annotation(rest)}"
              " (full list in step summary)", flush=True)
    return total


def print_partial_failures(root: Path, modules: list[str], exit_code: int | None = None) -> int:
    # 设备离线等情况下报告不完整，read_cases 会抛错；尽量把已落盘的失败用例打出来。
    # 返回已 annotation 的失败数；为 0 时调用方必须再打一条 lane 级 ::error::，
    # 否则整 shard 只剩 "Process completed with exit code 1" 无从定位
    cases = {}
    for module in modules:
        output = root / module / "build/outputs/androidTest-results/connected"
        for report in sorted(output.rglob("TEST-*.xml")):
            try:
                for case in ET.parse(report).iter("testcase"):
                    identity = module, case.get("classname"), case.get("name")
                    if all(identity):
                        cases.setdefault(identity, (report, case))
            except ET.ParseError:
                continue
    if cases:
        return print_failures(cases)
    print("::error::Instrumented lane produced no testcase reports "
          f"(gradle exit={exit_code}; emulator/device offline, instrumentation crash "
          "before tests ran, or compile failure in the connected task)", flush=True)
    return 1


def annotate_lane_failure(exit_code: int, context: str):
    print(f"::error::Instrumented lane failed (gradle exit={exit_code}, {context}) "
          "but reports contain no failing testcase: process crash/kill, device "
          "disconnect, or instrumentation aborted outside a testcase suspected; "
          "see gradle output above and emulator-host diagnostics artifact", flush=True)


def run_connected_tests(root: Path, env: dict[str, str]) -> int:
    try:
        serial = env.get("ANDROID_SERIAL", "")
        if not re.fullmatch(r"emulator-\d+", serial):
            raise ValueError("ANDROID_SERIAL must select an emulator")
        module_tasks = shlex.split(env.get("INSTRUMENTATION_MODULE_TASKS", ""))
        if len(module_tasks) != len(set(module_tasks)) or any(task not in MODULE_TASKS for task in module_tasks):
            raise ValueError("Unexpected or duplicate instrumentation module task")
        app_arguments = shlex.split(env.get("INSTRUMENTATION_APP_ARGUMENTS", ""))
        modules = ["app", *(MODULE_TASKS[task] for task in module_tasks)]

        def command(arguments):
            return subprocess.run(arguments, cwd=root, env=env).returncode

        def lane():
            if module_tasks:
                result = command(["./gradlew", *module_tasks, *GRADLE_FLAGS])
                if result:
                    return result, False
            return command(["./gradlew", ":app:connectedDebugAndroidTest", *app_arguments, *GRADLE_FLAGS]), True

        clear_reports(root, modules)
        result, app_ran = lane()
        if not app_ran:
            if not print_partial_failures(root, modules, result):
                annotate_lane_failure(result, "library module lane")
            return result
        try:
            original = read_cases(root, modules)
        except (OSError, ValueError, ET.ParseError):
            print_partial_failures(root, modules, result)
            raise
        if not result:
            for _, case in original.values():
                case_is_skipped(case, allow_skipped=True)
            return 0
        if not failures_are_focus_only(original):
            print("Lane failure is not exclusively a recognized window-focus readiness failure", flush=True)
            if not print_failures(original):
                annotate_lane_failure(result, "app lane")
            return result

        archive_reports(root, modules)
        print("Recovering emulator foreground once; replaying the complete unchanged test lane", flush=True)
        for arguments in [
            ["adb", "-s", serial, "shell", "am", "force-stop", "moe.ouom.neriplayer.debug"],
            ["adb", "-s", serial, "shell", "am", "start", "-W", "-a", "android.settings.SETTINGS"],
        ]:
            recovery_result = command(arguments)
            if recovery_result:
                print(f"::error::Emulator focus recovery failed (adb exit={recovery_result}): "
                      f"{' '.join(arguments)}", flush=True)
                return recovery_result
        clear_reports(root, modules)
        result, _ = lane()
        if result:
            if not print_partial_failures(root, modules, result):
                annotate_lane_failure(result, "focus-recovery replay lane")
            return result
        replayed = read_cases(root, modules)
        if original.keys() != replayed.keys():
            raise ValueError("Recovered lane changed its complete testcase identity set")
        original_skipped = {
            identity for identity, (_, case) in original.items()
            if (case.find("skipped") is not None or case.findall("failure"))
            and all(is_assumption_failure(failure) for failure in case.findall("failure"))
        }
        for identity, (_, case) in replayed.items():
            if case_is_skipped(case, allow_skipped=True) and identity not in original_skipped:
                raise ValueError(f"Recovered lane newly skipped a testcase: {identity}")
        return 0
    except (OSError, ValueError, ET.ParseError) as failure:
        # 环境校验失败/报告缺失/报告解析失败等路径此前只有普通日志行，
        # annotation 里只剩 exit code；统一打 ::error:: 说明原因
        print(f"::error::Connected test lane failed before a complete report was "
              f"available: {_escape_annotation(_clip(str(failure), 300))}", flush=True)
        return 1


if __name__ == "__main__":
    sys.exit(run_connected_tests(Path.cwd(), dict(os.environ)))

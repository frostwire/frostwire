#!/usr/bin/env python3
"""
FrostWire Android Launcher TUI

Interactive command-line launcher to build, install and run the FrostWire app
on Android devices (physical or emulator) without Android Studio.

Usage:
    python3 frostwire_launcher.py

Requirements:
    - Python 3.7+
    - rich (pip install rich)
    - adb in PATH
    - emulator in PATH (optional: only for AVD launching; a phone connected over adb is enough)
    - Android SDK at ANDROID_HOME or ANDROID_SDK_ROOT
"""

import functools
import os
import re
import shutil
import stat
import subprocess
import sys
import threading
import time
from dataclasses import dataclass
from typing import Optional

from rich.console import Console
from rich.live import Live
from rich.panel import Panel
from rich.prompt import Prompt, Confirm
from rich.table import Table
from rich.text import Text
from rich import box

console = Console()

FW_PACKAGE = "com.frostwire.android"


def run(cmd, capture=True, check=True, env=None):
    merged_env = {**os.environ}
    if env:
        merged_env.update(env)
    if "ANDROID_SDK_ROOT" not in merged_env and "ANDROID_HOME" in merged_env:
        merged_env["ANDROID_SDK_ROOT"] = merged_env["ANDROID_HOME"]
    try:
        result = subprocess.run(
            cmd,
            capture_output=capture,
            text=True,
            check=check,
            env=merged_env
        )
        return result
    except FileNotFoundError as e:
        console.print(f"[red]Error: '{cmd[0]}' not found in PATH. Is the Android SDK installed?[/red]")
        sys.exit(1)
    except OSError as e:
        console.print(f"[red]Error: '{cmd[0]}' cannot run on this machine: {e}[/red]")
        sys.exit(1)
    except subprocess.CalledProcessError as e:
        return e


@dataclass
class Device:
    serial: str
    state: str
    product: str
    model: str
    device: str
    transport_id: str

    @property
    def is_emulator(self) -> bool:
        return self.serial.startswith("emulator-")


@dataclass
class AvdImage:
    name: str
    path: str
    api: int
    abi: str


def get_adb_devices() -> list[Device]:
    result = run(["adb", "devices"])
    if result.returncode != 0:
        return []
    devices = []
    for line in result.stdout.strip().split("\n")[1:]:
        if not line.strip():
            continue
        parts = line.split("\t")
        if len(parts) < 2:
            continue
        serial = parts[0].strip()
        state = parts[1].strip()
        product = _get_prop(serial, "ro.build.product")
        model = _get_prop(serial, "ro.product.model")
        device_name = _get_prop(serial, "ro.product.device")
        transport_id = _get_prop(serial, "ro.adb.transport_id")
        devices.append(Device(serial, state, product, model, device_name, transport_id))
    return devices


def _get_prop(serial: str, key: str) -> str:
    result = run(["adb", "-s", serial, "shell", "getprop", key], capture=True, check=False)
    if result.returncode == 0 and result.stdout.strip():
        return result.stdout.strip()
    return "?"


def _sdk_roots() -> list[str]:
    roots = [os.environ.get("ANDROID_SDK_ROOT", ""), os.environ.get("ANDROID_HOME", ""),
             os.path.expanduser("~/Library/Android/sdk"), os.path.expanduser("~/Android/Sdk")]
    return [r for r in roots if r]


def _runs(path: str) -> bool:
    """True when `path` is an executable this machine can run (a legacy x86-64 emulator in
    sdk/tools, for one, fails with 'Bad CPU type' on Apple silicon without Rosetta)."""
    try:
        subprocess.run([path, "-version"], capture_output=True, timeout=20)
        return True
    except (OSError, subprocess.SubprocessError):
        return False


@functools.lru_cache(maxsize=1)
def find_emulator() -> Optional[str]:
    """The emulator binary to use, or None when this machine has none that runs.

    A developer may only use real hardware connected over adb: no emulator is then not an error."""
    candidates = [os.path.join(root, "emulator", "emulator") for root in _sdk_roots()]
    on_path = shutil.which("emulator")
    if on_path:
        candidates.append(on_path)
    for candidate in candidates:
        if os.path.isfile(candidate) and _runs(candidate):
            return candidate
    return None


def get_avds() -> list[str]:
    emulator = find_emulator()
    if emulator is None:
        return []
    result = run([emulator, "-list-avds"], capture=True, check=False)
    if result.returncode != 0:
        return []
    return [line.strip() for line in result.stdout.strip().split("\n") if line.strip()]


def get_sdk_images() -> list[AvdImage]:
    """Get available system images from the SDK."""
    android_sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME", "")
    if not android_sdk:
        return []
    images_dir = os.path.join(android_sdk, "platforms")
    images = []
    if os.path.isdir(images_dir):
        for platform in os.listdir(images_dir):
            platform_path = os.path.join(images_dir, platform)
            if os.path.isdir(platform_path):
                match = re.match(r"android-(\d+)", platform)
                if match:
                    api = int(match.group(1))
                    # Check for ABI subdirectory
                    system_images = os.path.join(android_sdk, "system-images", platform)
                    if os.path.isdir(system_images):
                        for abi in os.listdir(system_images):
                            abi_path = os.path.join(system_images, abi)
                            if os.path.isdir(abi_path):
                                images.append(AvdImage(name=platform, path=abi_path, api=api, abi=abi))
    return images


def get_package_manager() -> str:
    """Detect the package manager on the system for creating AVDs."""
    # Check for sdkmanager
    android_sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME", "")
    if android_sdk:
        sdkmanager = os.path.join(android_sdk, "cmdline-tools", "latest", "bin", "sdkmanager")
        if not os.path.exists(sdkmanager):
            sdkmanager = os.path.join(android_sdk, "tools", "bin", "sdkmanager")
        if os.path.exists(sdkmanager):
            return sdkmanager
    # Check in PATH
    result = run(["which", "sdkmanager"], capture=True, check=False)
    if result.returncode == 0 and result.stdout.strip():
        return result.stdout.strip()
    return ""


def create_avd(name: str, api: int, abi: str, device: str = "pixel_5") -> bool:
    """Create a new AVD from available system images."""
    sdkmanager = get_package_manager()
    android_sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME", "")

    console.print(f"[dim]Creating AVD '{name}' (API {api}, {abi})...[/dim]")

    # Use avdmanager to create the AVD
    cmd = [
        "avdmanager", "create", "avd",
        "-n", name,
        "-k", f"system-images;android-{api};{abi}",
        "-d", device
    ]

    result = run(cmd, capture=True, check=False)
    if result.returncode != 0:
        console.print(f"[yellow]avdmanager not available, trying echo approach...[/yellow]")
        console.print(f"[dim]To create AVD manually, run:[/dim]")
        console.print(f"  echo 'y' | avdmanager create avd -n {name} -k 'system-images;android-{api};{abi}' -d {device}")
        return False

    console.print(f"[green]AVD '{name}' created successfully.[/green]")
    return True


def delete_avd(name: str) -> bool:
    """Delete an existing AVD."""
    console.print(f"[dim]Deleting AVD '{name}'...[/dim]")
    result = run(["avdmanager", "delete", "avd", "-n", name, "-v"],
                 capture=True, check=False)
    if result.returncode != 0:
        # Try with echo y
        result = run(["bash", "-c", f"echo 'y' | avdmanager delete avd -n {name}"],
                     capture=True, check=False)
    if result.returncode != 0:
        console.print(f"[red]Failed to delete AVD: {result.stderr if result.stderr else result.stdout}[/red]")
        return False
    console.print(f"[green]AVD '{name}' deleted.[/green]")
    return True


def get_apk_path() -> Optional[str]:
    os.chdir(os.path.dirname(os.path.abspath(__file__)))
    result = run(
        ["find", ".", "-name", "*.apk", "-path", "*/build/outputs/apk/*", "-not", "-path", "*/lint/*"],
        capture=True,
        check=False
    )
    if result.returncode == 0 and result.stdout.strip():
        apks = result.stdout.strip().split("\n")
        for apk in apks:
            if "plus1Debug" in apk:
                return apk.strip()
        for apk in apks:
            if "plusDebug" in apk:
                return apk.strip()
        if apks:
            return apks[-1].strip()
    return None


def build_apk() -> Optional[str]:
    console.print()
    console.print("[bold cyan]Building APK...[/bold cyan]")
    os.chdir(os.path.dirname(os.path.abspath(__file__)))
    result = run(["./gradlew", "assemblePlus1Debug"], capture=True, check=False)

    if result.returncode != 0:
        console.print("[red]Build failed:[/red]")
        if result.stdout:
            console.print(result.stdout[-3000:])
        if result.stderr:
            console.print(result.stderr[-1000:])
        return None

    apk = get_apk_path()
    if not apk:
        console.print("[red]Could not find APK after build.[/red]")
        return None

    console.print(f"[green]Build successful: {apk}[/green]")
    return apk


def wait_for_device(serial: str, timeout: int = 90) -> bool:
    console.print(f"[dim]Waiting for device {serial} to boot...[/dim]")
    for _ in range(timeout):
        result = run(["adb", "-s", serial, "shell", "getprop", "sys.boot_completed"],
                     capture=True, check=False)
        if result.returncode == 0 and result.stdout.strip() == "1":
            console.print("[green]Device booted.[/green]")
            return True
        time.sleep(1)
    console.print("[yellow]Boot wait timeout.[/yellow]")
    return False


def install_apk(apk: str, serial: str) -> bool:
    console.print(f"[dim]Installing on {serial}...[/dim]")
    result = run(["adb", "-s", serial, "install", "-r", "-d", apk],
                 capture=True, check=False)
    if result.returncode != 0:
        console.print(f"[red]Install failed: {result.stderr}[/red]")
        return False
    console.print("[green]APK installed.[/green]")
    return True


def launch_app(serial: str) -> None:
    console.print("[dim]Launching FrostWire...[/dim]")
    run(["adb", "-s", serial, "shell", "am", "start", "-n",
         "com.frostwire.android/.MainActivity"], capture=True, check=False)
    run(["adb", "-s", serial, "shell", "monkey", "-p", "com.frostwire.android", "-c",
         "android.intent.category.LAUNCHER", "1"], capture=True, check=False)
    console.print("[green]App launched.[/green]")


def rebuild_and_relaunch(serial: str) -> bool:
    """Build the selected APK, reinstall it, and relaunch on the same device."""
    apk = build_apk()
    if not apk:
        return False
    if not install_apk(apk, serial):
        return False
    launch_app(serial)
    return True


def run_emulator(avd: str, wipe_data: bool = False) -> Optional[str]:
    console.print(f"[dim]Booting emulator: {avd}[/dim]")
    
    sdk_emulator = find_emulator()
    if sdk_emulator is None:
        console.print("[red]No runnable emulator on this machine; use a device connected over adb.[/red]")
        return None
    
    cmd = [sdk_emulator, "-avd", avd, "-no-snapshot-load", "-no-snapshot-save", "-gpu", "swiftshader_indirect"]
    if wipe_data:
        cmd.append("-wipe-data")

    console.print(f"[dim]Running: {' '.join(cmd)}[/dim]")
    # Detach emulator process so it survives script exit (Ctrl+C)
    proc = subprocess.Popen(cmd, 
                           stdout=subprocess.DEVNULL, 
                           stderr=subprocess.DEVNULL,
                           start_new_session=True)

    # Wait for boot (up to 3 minutes for cold boot)
    for i in range(180):
        devices = get_adb_devices()
        emulator_found = False
        for d in devices:
            if d.is_emulator:
                emulator_found = True
                result = run(["adb", "-s", d.serial, "shell", "getprop", "sys.boot_completed"],
                            capture=True, check=False)
                if result.returncode == 0 and result.stdout.strip() == "1":
                    console.print(f"[green]Emulator {avd} booted as {d.serial}.[/green]")
                    return d.serial
        if i % 10 == 0:
            console.print(f"[dim]Waiting for emulator... ({i}s)[/dim]")
        time.sleep(1)

    # Emulator continues running in background even after timeout
    console.print("[yellow]Emulator boot timeout - but emulator continues in background.[/yellow]")
    console.print("[dim]Run script again to check if emulator has booted.[/dim]")
    return None


def print_devices_table(devices: list[Device], avds: list[str], sdk_images: list[AvdImage]) -> tuple[Table, list]:
    table = Table(title="[bold]Android Devices & Emulators[/bold]", box=box.ROUNDED)
    table.add_column("#", style="cyan", width=3)
    table.add_column("Identifier", style="magenta")
    table.add_column("Type", style="yellow")
    table.add_column("State", style="green")
    table.add_column("Details", style="white")

    options = []
    idx = 1

    # Running devices
    for d in devices:
        state = "[green]device[/green]" if d.state == "device" else f"[yellow]{d.state}[/yellow]"
        dtype = "[cyan]emulator[/cyan]" if d.is_emulator else "[green]physical[/green]"
        table.add_row(str(idx), d.serial, dtype, state, f"{d.model} / {d.product}")
        if d.is_emulator and d.state == "device":
            options.append(("emulator_running", d.serial))
        else:
            options.append(("device", d.serial))
        idx += 1

    # Available AVDs
    for avd in avds:
        running = any(d.serial == avd for d in devices)
        if not running:
            table.add_row(str(idx), avd, "[yellow]avd[/yellow]", "[dim]stopped[/dim]", avd)
            options.append(("avd_stopped", avd))
            idx += 1

    # Logcat option for each running device
    for d in devices:
        if d.state == "device":
            table.add_row(str(idx), d.serial, "[cyan]logcat[/cyan]", "[dim]--[/dim]",
                         f"View logcat for {d.model}")
            options.append(("logcat", d.serial))
            idx += 1

    # AVD creation option (only where an emulator can run)
    if sdk_images and find_emulator():
        table.add_row(str(idx), "+new", "[bold green]create AVD[/bold green]", "[dim]--[/dim]",
                     "Create a new emulator from SDK system images")
        options.append(("create_avd", ""))
        idx += 1

    return table, options


def handle_create_avd(sdk_images: list[AvdImage]):
    """Interactively create a new AVD."""
    if not sdk_images:
        console.print("[yellow]No SDK system images found. Install via sdkmanager.[/yellow]")
        return

    # Group by API level
    by_api = {}
    for img in sdk_images:
        if img.api not in by_api:
            by_api[img.api] = []
        by_api[img.api].append(img)

    console.print()
    console.print("[bold]Available API levels:[/bold]")
    api_levels = sorted(by_api.keys(), reverse=True)
    for api in api_levels:
        count = len(by_api[api])
        console.print(f"  API {api}: {count} image(s)")

    api_choice = Prompt.ask(
        "[dim]Select API level (or 'q' to cancel)[/dim]",
        choices=[str(a) for a in api_levels] + ["q"],
        default="q"
    )
    if api_choice == "q":
        return

    api = int(api_choice)
    abis = sorted(set(img.abi for img in by_api[api]))
    abi_choice = Prompt.ask(
        "[dim]Select ABI[/dim]",
        choices=abis + ["q"],
        default="q"
    )
    if abi_choice == "q":
        return

    avd_name = Prompt.ask("[dim]AVD name (e.g. FrostWire_15_Pixel7)[/dim]")

    # Check if name already exists
    existing = get_avds()
    if avd_name in existing:
        if not Confirm.ask(f"[yellow]AVD '{avd_name}' already exists. Delete it first?[/yellow]", default=False):
            return
        delete_avd(avd_name)

    create_avd(avd_name, api, abi_choice)


def handle_avd_options(avd_name: str) -> str:
    """Show options for a stopped AVD and return the choice."""
    console.print()
    prompt = Prompt.ask(
        f"[bold]AVD '{avd_name}' is stopped. Select action:[/bold]\n"
        f"  [bright_cyan]\\[l]aunch[/bright_cyan] - Boot the emulator and install the APK\n"
        f"  [bright_red]\\[d]elete[/bright_red] - Delete this AVD permanently\n"
        f"  [bright_white]\\[c]ancel[/bright_white] - Return to device selection",
        choices=["l", "d", "c"],
        default="l"
    )
    if prompt == "l":
        return "launch"
    elif prompt == "d":
        return "delete"
    else:
        return "cancel"


class LogcatReader:
    """Reads adb logcat for a specific package and feeds it to a Rich display."""

    def __init__(self, serial: str, package: str = FW_PACKAGE, buffer_lines: int = 500):
        self.serial = serial
        self.package = package
        self.buffer_lines = buffer_lines
        self._lines: list[str] = []
        self._stop_event = threading.Event()
        self._thread: threading.Thread | None = None

    def _filter_tag(self, line: str) -> bool:
        """Return True if the logcat line is from our package or related system services."""
        if self.package in line:
            return True
        # Also include common FrostWire-related tags
        related_tags = (
            "FrostWire",
            "SystemUtils",
            "MusicUtils",
            "TransferManager",
            "Engine",
            "Telluride",
            "AudioPlayer",
            "SearchPerformer",
        )
        for tag in related_tags:
            if f"/{tag}" in line or f"[{tag}]" in line:
                return True
        return False

    def _read_loop(self, process: subprocess.Popen):
        """Read stdout from the logcat process line by line."""
        try:
            for line in iter(process.stdout.readline, ""):
                if self._stop_event.is_set():
                    break
                if not line:
                    break
                decoded = line.decode("utf-8", errors="replace").rstrip()
                if decoded and self._filter_tag(decoded):
                    self._lines.append(decoded)
                    if len(self._lines) > self.buffer_lines:
                        self._lines.pop(0)
        except Exception:
            pass

    def start(self) -> "LogcatReader":
        """Start the logcat reader thread. Returns self for chaining."""
        # Clear logcat first to get fresh output
        subprocess.run(["adb", "-s", self.serial, "logcat", "-c"],
                       capture_output=True, check=False)
        time.sleep(0.5)

        cmd = [
            "adb", "-s", self.serial, "logcat",
            "-v", "threadtime",   # timestamp | pid | tid | tag: message
            "--pid=" + str(subprocess.run(
                ["adb", "-s", self.serial, "shell", "pidof", self.package],
                capture_output=True, text=True, check=False
            ).stdout.strip() or "0")
        ]

        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE)

        self._thread = threading.Thread(target=self._read_loop, args=(proc,), daemon=True)
        self._thread.start()
        return self

    def stop(self):
        """Stop the logcat reader."""
        self._stop_event.set()
        if self._thread:
            self._thread.join(timeout=3)
        self._thread = None

    def get_lines(self) -> list[str]:
        """Return the collected log lines."""
        return list(self._lines)


def run_logcat_tui(serial: str):
    """Interactive TUI showing live FrostWire logcat output."""
    console.print()
    console.print(f"[bold cyan]FrostWire Logcat — {serial}[/bold cyan]")
    console.print("[dim]Press Ctrl+C to stop logging and return to launcher.[/dim]")
    console.print()

    reader = LogcatReader(serial).start()
    lines: list[str] = []
    stopped = threading.Event()

    def refresh_loop():
        while not stopped.is_set():
            lines[:] = reader.get_lines()
            time.sleep(0.5)

    refresh_thread = threading.Thread(target=refresh_loop, daemon=True)
    refresh_thread.start()

    try:
        while not stopped.is_set():
            current_lines = reader.get_lines()
            if current_lines != lines[:len(current_lines)]:
                lines[:] = current_lines
            if lines:
                console.print("\n".join(f"[dim]{l}[/dim]" for l in lines[-50:]), end="")
                console.print("", end="\r")
            time.sleep(0.3)
    except KeyboardInterrupt:
        stopped.set()
        reader.stop()
        console.print()
        console.print("[yellow]Logcat stopped.[/yellow]")
        console.print()
        console.print("[bold]Available actions:[/bold]")
        console.print("  [cyan]r[/cyan] — refresh the connected device list")
        console.print("  [cyan]b[/cyan] — build, reinstall, and relaunch FrostWire on this device")
        console.print("  [cyan]q[/cyan] — quit the launcher")
        prompt = Prompt.ask(
            "[bold]Select action (r/b/q)[/bold]",
            choices=["r", "b", "q"],
            default="r"
        )
        if prompt == "q":
            console.print("[dim]Exiting.[/dim]")
            sys.exit(0)
        if prompt == "b":
            if rebuild_and_relaunch(serial):
                console.print(f"[bold green]FrostWire rebuilt and relaunched on {serial}[/bold green]")
                run_logcat_tui(serial)
            return


def main():
    os.chdir(os.path.dirname(os.path.abspath(__file__)))

    console.print(Panel.fit(
        "[bold cyan]FrostWire Android Launcher[/bold cyan]\n"
        "Build · Install · Run · Manage Emulators",
        box=box.DOUBLE,
        style="cyan"
    ))
    console.print()

    devices = get_adb_devices()
    avds = get_avds()
    sdk_images = get_sdk_images()
    sdkmanager = get_package_manager()

    if sdkmanager:
        console.print(f"[dim]SDK manager: {sdkmanager}[/dim]")
    if sdk_images:
        apis = sorted(set(img.api for img in sdk_images), reverse=True)
        console.print(f"[dim]Available SDK images: API {apis}[/dim]")
    console.print()

    if find_emulator() is None:
        console.print("[dim]No emulator installed here: only devices connected over adb are listed.[/dim]")
    if not devices:
        console.print("[yellow]No device connected. Plug in a phone over USB, enable USB debugging "
                      "and accept the prompt on the phone, then run this again.[/yellow]")
    console.print()

    table, options = print_devices_table(devices, avds, sdk_images)
    console.print(table)
    console.print()
    
    # Default to first running emulator if available
    running_emulators = [d for d in devices if d.is_emulator and d.state == "device"]
    default_choice = "1" if running_emulators else "q"
    
    if running_emulators:
        console.print(f"[bright_green]Tip: Select #{default_choice} to use the running emulator (fast rebuild & install)[/bright_green]")
        console.print()

    choices = [str(i + 1) for i in range(len(options))]
    choice = Prompt.ask(
        "[bold]Select device # (or 'q' to quit)[/bold]",
        choices=choices + ["q"],
        default=default_choice
    )

    if choice == "q":
        console.print("[dim]Exiting.[/dim]")
        sys.exit(0)

    try:
        idx = int(choice) - 1
        kind, ident = options[idx]
    except (ValueError, IndexError):
        console.print("[red]Invalid selection.[/red]")
        sys.exit(1)

    # Handle AVD creation
    if kind == "create_avd":
        handle_create_avd(sdk_images)
        console.print()
        console.print("[dim]Returning to device list...[/dim]")
        main()  # Restart
        return

    # Handle emulator shutdown
    if kind == "emulator_running":
        console.print()
        action = Prompt.ask(
            f"[bold]Emulator '{ident}' is running. Select action:[/bold]\n"
            f"  [bright_cyan]\\[u]se[/bright_cyan] - Build APK and install on this emulator\n"
            f"  [bright_red]\\[s]hutdown[/bright_red] - Kill the emulator process\n"
            f"  [bright_white]\\[c]ancel[/bright_white] - Return to device selection",
            choices=["u", "s", "c"],
            default="u"
        )
        if action == "s":
            console.print(f"[dim]Shutting down emulator {ident}...[/dim]")
            run(["adb", "-s", ident, "emu", "kill"], capture=True, check=False)
            console.print(f"[green]Emulator {ident} shutdown.[/green]")
            console.print()
            console.print("[dim]Returning to device list...[/dim]")
            main()
            return
        elif action == "c":
            console.print()
            console.print("[dim]Returning to device list...[/dim]")
            main()
            return
        # else action == "u": proceed to build and install

    # Check if any emulator is already running
    running_emulators = [d for d in devices if d.is_emulator and d.state == "device"]
    
    # Handle AVD options (if stopped)
    if kind == "avd_stopped":
        # If an emulator is already running, offer to reuse it
        if running_emulators:
            console.print()
            console.print(f"[yellow]Emulator '{running_emulators[0].serial}' is already running.[/yellow]")
            reuse = Confirm.ask(
                f"[bold]Reuse running emulator instead of booting '{ident}'?[/bold]",
                default=True
            )
            if reuse:
                serial = running_emulators[0].serial
                console.print(f"[green]Using running emulator: {serial}[/green]")
                kind = "emulator_reuse"  # Skip boot step
            else:
                action = handle_avd_options(ident)
                if action == "delete":
                    handle_delete_avd(ident)
                    console.print()
                    console.print("[dim]Returning to device list...[/dim]")
                    main()
                    return
                elif action == "cancel":
                    console.print()
                    console.print("[dim]Returning to device list...[/dim]")
                    main()
                    return
                # else action == "launch": proceed to boot the emulator
        else:
            action = handle_avd_options(ident)
            if action == "delete":
                handle_delete_avd(ident)
                console.print()
                console.print("[dim]Returning to device list...[/dim]")
                main()
                return
            elif action == "cancel":
                console.print()
                console.print("[dim]Returning to device list...[/dim]")
                main()
                return
            # else action == "launch": proceed to boot the emulator

    # Build APK
    apk = build_apk()
    if not apk:
        sys.exit(1)

    # Handle AVD boot (only if not reusing)
    if kind == "avd_stopped":
        serial = run_emulator(ident)
        if not serial:
            sys.exit(1)
    elif kind == "emulator_reuse":
        # Already have serial from above, just use it
        pass
    else:
        serial = ident
        d = next((d for d in devices if d.serial == serial), None)
        if d and d.state != "device":
            wait_for_device(serial)

    # Install and launch
    if not install_apk(apk, serial):
        sys.exit(1)

    launch_app(serial)

    console.print()
    console.print(f"[bold green]Done! FrostWire running on {serial}[/bold green]")

    run_logcat_tui(serial)


def headless_run(
    avd: Optional[str] = None,
    serial: Optional[str] = None,
    skip_build: bool = False,
    no_launch: bool = False,
    wipe_data: bool = False,
) -> str:
    """
    Non-interactive build/install/run for CI and agent automation.

    Returns the adb serial of the target device.
    Raises SystemExit on failure.
    """
    os.chdir(os.path.dirname(os.path.abspath(__file__)))

    target_serial = serial
    if not target_serial:
        devices = get_adb_devices()
        running = [d for d in devices if d.is_emulator and d.state == "device"]
        if running:
            target_serial = running[0].serial
            console.print(f"[bright_cyan]Headless: reusing emulator {target_serial}[/bright_cyan]")
        elif avd:
            target_serial = run_emulator(avd, wipe_data=wipe_data)
            if not target_serial:
                console.print(f"[red]Failed to boot AVD {avd}[/red]")
                sys.exit(2)
        else:
            avds = get_avds()
            if not avds:
                console.print("[red]No AVD and no running emulator. Create one with the interactive TUI.[/red]")
                sys.exit(2)
            # Prefer newer AVDs (name sort reverse often puts 15/16 first)
            preferred = None
            for name in avds:
                if "15" in name or "16" in name or "Pixel_9" in name:
                    preferred = name
                    break
            preferred = preferred or avds[0]
            console.print(f"[bright_cyan]Headless: booting AVD {preferred}[/bright_cyan]")
            target_serial = run_emulator(preferred, wipe_data=wipe_data)
            if not target_serial:
                sys.exit(2)

    if not wait_for_device(target_serial, timeout=120):
        # May already be booted; continue if adb sees it as device
        devices = get_adb_devices()
        if not any(d.serial == target_serial and d.state == "device" for d in devices):
            console.print(f"[red]Device {target_serial} not ready[/red]")
            sys.exit(2)

    if skip_build:
        apk = get_apk_path()
        if not apk:
            console.print("[yellow]No existing APK; building…[/yellow]")
            apk = build_apk()
    else:
        apk = build_apk()
    if not apk:
        sys.exit(1)

    if not install_apk(apk, target_serial):
        sys.exit(1)

    if not no_launch:
        launch_app(target_serial)
        console.print(f"[bold green]Done! FrostWire running on {target_serial}[/bold green]")
    else:
        console.print(f"[bold green]Installed on {target_serial} (not launched)[/bold green]")

    return target_serial


def parse_args(argv: list[str]):
    import argparse
    p = argparse.ArgumentParser(
        description="FrostWire Android launcher (interactive TUI or headless automation)",
    )
    p.add_argument("--quick", "-q", action="store_true",
                   help="Build+install+launch on first running emulator (no menu)")
    p.add_argument("--headless", action="store_true",
                   help="Non-interactive: boot AVD if needed, build, install, launch")
    p.add_argument("--avd", type=str, default=None,
                   help="AVD name for --headless when no emulator is running")
    p.add_argument("--serial", type=str, default=None,
                   help="adb serial to use (emulator-5554 or device id)")
    p.add_argument("--skip-build", action="store_true",
                   help="Reuse existing plus1Debug APK if present")
    p.add_argument("--no-launch", action="store_true",
                   help="Install only; do not start MainActivity")
    p.add_argument("--wipe-data", action="store_true",
                   help="Cold boot emulator with -wipe-data")
    return p.parse_args(argv)


if __name__ == "__main__":
    try:
        args = parse_args(sys.argv[1:])
        if args.quick or args.headless or args.avd or args.serial:
            headless_run(
                avd=args.avd,
                serial=args.serial,
                skip_build=args.skip_build,
                no_launch=args.no_launch,
                wipe_data=args.wipe_data,
            )
            sys.exit(0)

        main()
    except KeyboardInterrupt:
        console.print()
        console.print("[yellow]Script interrupted. Emulator (if running) continues in background.[/yellow]")
        sys.exit(0)

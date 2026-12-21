"""Give the unsigned Enhanced build a separate SideStore identity."""
from pathlib import Path
import plistlib
import sys
from zipfile import ZipFile

source = Path(sys.argv[1])
root = Path(__file__).resolve().parents[1]
config = dict(line.split("=", 1) for line in
              (root / "iosApp/Configuration/Version.xcconfig").read_text().splitlines() if "=" in line)
build = config["CURRENT_PROJECT_VERSION"]
version = config["MARKETING_VERSION"]
generated = (root / "composeApp/build/generated/runtime-config/kotlin/com/nuvio/app/core/build/AppVersionConfig.kt").read_text()
if not build.isdecimal() or not {f'const val VERSION_NAME = "{version}"', f"const val VERSION_CODE = {build}"} <= {line.strip() for line in generated.splitlines()}:
    raise ValueError("Rebuild the About screen version before packaging")
destination = source.with_name(f"Nuvio-Compare-{build}.ipa")
identifier = "app.nuvio.localcompare"
if source.resolve() == destination.resolve():
    raise ValueError("Expected the original unsigned IPA")
seen = set()
with ZipFile(source) as original, ZipFile(destination.with_suffix(".partial"), "w") as output:
    for entry in original.infolist():
        path = Path(entry.filename)
        data = original.read(entry)
        if path.name == "Info.plist" and path.parent.suffix in {".app", ".appex"}:
            info = plistlib.loads(data)
            widget = path.parent.suffix == ".appex"
            if info["CFBundleVersion"] != build or info["CFBundleShortVersionString"] != version:
                raise ValueError(f"Version mismatch in {path}. Rebuild before packaging.")
            info["CFBundleIdentifier"] = identifier + (".DownloadsWidgetExtension" if widget else "")
            info["CFBundleDisplayName"] = "Compare Downloads" if widget else "Nuvio Compare"
            seen.add(info["CFBundleIdentifier"])
            data = plistlib.dumps(info, fmt=plistlib.FMT_BINARY)
        elif path.name == "InfoPlist.strings" and path.parent.parent.suffix == ".app":
            info = plistlib.loads(data)
            if "CFBundleDisplayName" in info:
                info["CFBundleDisplayName"] = "Nuvio Compare"
                data = plistlib.dumps(info, fmt=plistlib.FMT_BINARY)
        output.writestr(entry, data)
assert seen == {identifier, identifier + ".DownloadsWidgetExtension"}
with ZipFile(destination.with_suffix(".partial")) as test:
    assert test.testzip() is None
destination.with_suffix(".partial").replace(destination)
print(destination)

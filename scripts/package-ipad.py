"""Give the unsigned Enhanced build a separate SideStore identity."""
from pathlib import Path
import plistlib
import sys
from zipfile import ZipFile

source = Path(sys.argv[1])
destination = source.with_name("Nuvio-Compare-170.ipa")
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
            info["CFBundleVersion"] = "170"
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

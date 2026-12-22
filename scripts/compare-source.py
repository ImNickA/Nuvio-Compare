"""Generate a SideStore source for an unsigned GitHub release."""
import datetime
import hashlib
import json
import plistlib
import re
import sys
from pathlib import Path
from zipfile import ZipFile

repo, filename = sys.argv[1:]
if not re.fullmatch(r"[\w.-]+/[\w.-]+", repo):
    raise ValueError("Specify a GitHub owner/repository")
ipa = Path(filename)
with ZipFile(ipa) as package:
    info, = [plistlib.loads(package.read(name)) for name in package.namelist()
             if name.endswith(".app/Info.plist")]
    if info["CFBundleIdentifier"] != "app.nuvio.localcompare":
        raise ValueError("Unexpected bundle ID")
build = info["CFBundleVersion"]
base = f"https://github.com/{repo}/releases/download/build-{build}"
icon = f"{base}/app-icon-1024.png"
version = dict(version=info["CFBundleShortVersionString"], buildVersion=build,
               date=datetime.datetime.fromtimestamp(ipa.stat().st_mtime, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
               minOSVersion=info["MinimumOSVersion"], size=ipa.stat().st_size,
               downloadURL=f"{base}/{ipa.name}", sha256=hashlib.sha256(ipa.read_bytes()).hexdigest())
privacy = {k:v for k,v in info.items() if k.endswith("UsageDescription")}
app = dict(name="Nuvio Compare", bundleIdentifier=info["CFBundleIdentifier"],
           developerName="Unofficial Nuvio Compare", iconURL=icon,
           localizedDescription="Compare English audio streams and use AirPlay. Use a local profile or sign in with Nuvio.",
           versions=[version], appPermissions=dict(entitlements=[], privacy=privacy))
print(json.dumps(dict(name="Nuvio Compare", apps=[app], iconURL=icon, news=[]), indent=2))

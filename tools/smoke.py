"""Exercise the installed test build on a fresh CI emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=30, text=True)

def launch():
    adb("shell","am","start","-W","-n","cc.stkmn.kalplan/.MainActivity")

def find(label, tap=False):
    for attempt in range(12):
        time.sleep(1)
        try:
            adb("shell","uiautomator","dump","/sdcard/state.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/state.xml"))
        except (ET.ParseError, subprocess.SubprocessError):
            continue
        for n in root.iter("node"):
            if n.get("package")=="cc.stkmn.kalplan" and label in n.get("text",""):
                if tap:
                    a,b,c,d=map(int,re.findall(r"\d+",n.get("bounds")))
                    adb("shell","input","tap",str((a+c)//2),str((b+d)//2))
                return
        if attempt in (3,6,9):
            adb("shell","input","swipe","520","1600","520","680","400")
    raise AssertionError("Not visible: "+label)

try:
    adb("shell","wm","size","1080x2400")
    adb("shell","wm","density","380")
    launch()
    find("Demo",True)
    find("Zoom")
    adb("shell","am","force-stop","cc.stkmn.kalplan")
    launch()
    find("Zoom")
    find("Unclear",True)
    find("Workshop")
    find("Calendar",True)
    find("Timeline")
    find("Settings",True)
    find("Accounts",True)
    find("Add account")
finally:
    print(adb("logcat","-d","-s","AndroidRuntime:E")[-3000:])

"""Remove the retired settings Activity and keyboard-mode branches from the base DEX."""
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile


def once(source, pattern, replacement):
    source, count = re.subn(pattern, lambda _: replacement, source, flags=re.S | re.M)
    if count != 1:
        raise ValueError(f"Unexpected base APK: {pattern!r} matched {count} times")
    return source


def clean(pkg):
    for path in [pkg / "MainActivity.smali", *pkg.glob("MainActivity$*.smali"),
                 pkg / "KeyboardService$RootInterceptorLayout.smali"]:
        path.unlink()
    prefs = pkg / "Prefs.smali"
    s = prefs.read_text(encoding="utf-8")
    for name in ("getUseNewVersion", "setUseNewVersion", "getKoLayout", "setKoLayout"):
        s = once(s, rf"^\.method public final {name}\(.*?^\.end method\n", "")
    # Structural changes invalidate the original Kotlin metadata.
    metadata = r"^\.annotation runtime Lkotlin/Metadata;.*?^\.end annotation\n"
    prefs.write_text(once(s, metadata, ""), encoding="utf-8")
    service = pkg / "KeyboardService.smali"
    s = once(service.read_text(encoding="utf-8"), metadata, "")
    s = s.replace("        Lcom/thock/keyboard/KeyboardService$RootInterceptorLayout;,\n", "")
    s = once(s, r"^\.field private extOn:Z\n", "")
    s = once(s, r"^\.method public static final synthetic access\$getExtOn\$p\(.*?^\.end method\n", "")
    s = once(s, r"^\.method private final wantedKoLayout\(\)I.*?^\.end method\n", "")
    # The extension supplies its own Korean layouts. Base rows always use layout 0.
    s = once(s, r"    :cond_0\n    iget v0, p0, [^\n]+->koLayout:I\s+invoke-direct [^\n]+->wantedKoLayout\(\)I.*?\n    :cond_3\n",
             "    :cond_0\n    :cond_3\n")
    s = once(s, r"    invoke-direct [^\n]+->wantedKoLayout\(\)I\s+move-result v0\s+iput v0, [^\n]+->koLayout:I\n", "")
    s = once(s, r"    invoke-direct [^\n]+->wantedKoLayout\(\)I\s+move-result v3\s+if-eqz v3, :cond_5.*?\n    :cond_5\n", "")
    s = once(s, r"    iget v0, p0, [^\n]+->koLayout:I\s+const/4 v1, 0x1\s+if-ne v0, v1, :cond_0.*?\n    :cond_0\n",
             "    :cond_0\n")
    s = once(s, r"^\.field private koLayout:I\n", "")
    s, count = re.subn(r"    iget (v\d+), [^\n]+->koLayout:I", r"    const/16 \1, 0x0", s)
    if count != 3 or "wantedKoLayout" in s:
        raise ValueError("Unexpected base layout references")
    start = s.index(".method private final currentSignature()")
    end = s.index(".end method", start)
    signature = s[start:end]
    signature = once(signature, r"(?:    iget-object v4, p0, [^\n]+->prefs:).*?    new-instance v2,", "    new-instance v2,")
    signature = once(signature, r'    const-string v2, "\|v".*?    invoke-virtual \{v0\},', "    invoke-virtual {v0},")
    s = s[:start] + signature + s[end:]
    start = s.index(".method public onCreateInputView()")
    root = s.index('->buildRoot()Landroid/view/View;', start)
    start = s.index('    move-result-object v0', root)
    end = s.index('.end method', start)
    s = s[:start] + """    move-result-object v0
    invoke-static {p0, v0}, Lcom/thock/keyboard/Ext;->inputRoot(Landroid/inputmethodservice/InputMethodService;Landroid/view/View;)Landroid/view/View;
    move-result-object v0
    return-object v0
""" + s[end:]
    s, count = re.subn(r"    iget-boolean (v\d+), [^\n]+->extOn:Z\s+if-eqz \1, :cond_0\n", "", s)
    if count != 3 or any(x in s for x in ("extOn", "getUseNewVersion", "RootInterceptorLayout;")):
        raise ValueError("Unexpected keyboard service hooks")
    service.write_text(s, encoding="utf-8")


def build(base, work, jar):
    # Resources and all other DEX files stay byte-for-byte in the original APK.
    seed = work / "service.apk"
    with zipfile.ZipFile(base) as src, zipfile.ZipFile(seed, "w") as out:
        out.writestr("classes.dex", src.read("classes3.dex"))
    decoded = work / "service"
    java = str(Path(os.environ["JAVA_HOME"]) / "bin" / "java") if "JAVA_HOME" in os.environ else "java"
    subprocess.run([java, "-jar", jar, "d", "-r", "-o", decoded, seed], check=True)
    clean(decoded / "smali/com/thock/keyboard")
    rebuilt = work / "service-clean.apk"
    subprocess.run([java, "-jar", jar, "b", decoded, "-o", rebuilt], check=True)
    with zipfile.ZipFile(rebuilt) as apk:
        (work / "classes3.dex").write_bytes(apk.read("classes.dex"))


if __name__ == "__main__":
    build(sys.argv[1], Path(sys.argv[2]), sys.argv[3])

"""Prepare the original v5.5.0 smali tree for the current Java implementation."""
from pathlib import Path
import sys
from clean_base import clean

pkg = Path(sys.argv[1]) / "smali_classes3/com/thock/keyboard"
for name in ("Ext", "SettingsUi", "CjEngine", "NaraEngine", "LineIcon", "SwitchList"):
    for path in [pkg / (name + ".smali"), *pkg.glob(name + "$*.smali")]:
        path.unlink(missing_ok=True)
clean(pkg)

"""Archive all tracked sources, including native submodules; never includes signing material."""
from pathlib import Path
import subprocess
import zipfile

root = Path(__file__).resolve().parents[1]
files = subprocess.check_output(['git', 'ls-files', '--recurse-submodules', '-z'], cwd=root).decode().split('\0')
(root / 'dist').mkdir(exist_ok=True)
with zipfile.ZipFile(root / 'dist/wgkeytest-source.zip', 'w', zipfile.ZIP_DEFLATED) as archive:
    for name in files:
        if not name:
            continue
        path = root / name
        if path.is_file() and path.suffix not in {'.p12', '.jks', '.keystore', '.key'}:
            archive.write(path, 'wgkeytest/' + name)

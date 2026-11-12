"""Verify vendored avatar files against the recorded shared-source digest."""
import hashlib,json
from pathlib import Path
root=Path(__file__).resolve().parents[1]
manifest=json.loads((root/'avatar-source.json').read_text())
package='ghosttablet'
for name,digest in manifest['sha256'].items():
    if Path(name).name!=name or not name.endswith('.kt'):raise ValueError('Invalid source path')
    text=(root/'app/src/main/java/com/adam'/package/name).read_text(encoding='utf-8').replace('\r\n','\n').replace(package,'@PACKAGE@')
    assert hashlib.sha256(text.encode()).hexdigest()==digest,'Shared avatar changed independently: '+name
print('PASS: shared avatar manifest matches',len(manifest['sha256']),'source files')

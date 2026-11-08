"""Run: python tools/check_avatar_shaders.py [path/to/glslangValidator]."""
from pathlib import Path
import re
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[1]
sources = list(root.glob('app/src/main/java/com/adam/*/GhostRenderer.kt'))
if len(sources) != 1:
    raise SystemExit('Expected one GhostRenderer.kt')
text = sources[0].read_text(encoding='utf-8')
with tempfile.TemporaryDirectory(prefix='ghost-shaders-') as directory:
    paths = []
    for name, extension in [('VERTEX', 'vert'), ('FRAGMENT', 'frag')]:
        shader = re.search('private val ' + name + '="""(.*?)"""', text, re.S)
        if shader is None:
            raise SystemExit('Missing shader: ' + name)
        path = Path(directory) / ('ghost.' + extension)
        path.write_text('#version 100\n' + shader.group(1), encoding='utf-8')
        paths.append(str(path))
    subprocess.run([sys.argv[1] if len(sys.argv) > 1 else 'glslangValidator', '-l', *paths], check=True)
print('GLES_2_SHADERS_OK')


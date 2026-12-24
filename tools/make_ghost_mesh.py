"""Makes app/src/main/assets/ghost/sheet.bin from the desktop app's 3D Ghost: every second row and column of his sheet.

python tools/make_ghost_mesh.py ../desk-top-ai/core/assets/ghost/ghost.glb
File: "GHO1", corner count, index count, then place 3 + facing 3 + how far down the sheet 1 (floats), then indices (unsigned short).
"""
import json, struct, sys
from pathlib import Path
import numpy as np

raw = Path(sys.argv[1]).read_bytes()
size = struct.unpack('<I', raw[12:16])[0]
info, data = json.loads(raw[20:20 + size]), raw[28 + size:]
part = info['meshes'][0]['primitives'][0]


def read(i, width, kind):
    a = info['accessors'][i]; v = info['bufferViews'][a['bufferView']]
    return np.frombuffer(data, kind, a['count'] * width, v.get('byteOffset', 0) + a.get('byteOffset', 0)).reshape(-1, width)


at = part['attributes']
place, facing, sheet = read(at['POSITION'], 3, '<f4'), read(at['NORMAL'], 3, '<f4'), read(at['TEXCOORD_0'], 2, '<f4')
faces = read(part['indices'], 1, '<u2').reshape(-1, 3).astype(int)
row = np.rint((1 - sheet[:, 1]) * 144).astype(int)
near = [set() for _ in place]
for a, b, c in faces:
    near[a] |= {b, c}; near[b] |= {a, c}; near[c] |= {a, b}
# walk round each row of the sheet, starting each one below the start of the last, to put the corners in a grid
top = int(np.where(row == 0)[0][0])
grid, start, turn = [], None, None
for r in range(1, 145):
    if r == 1:
        start = next(iter(near[top]))
    else:
        below = [n for n in near[start] if row[n] == r]
        up = place[start] - place[grid[-2][0]] if len(grid) > 1 else place[start] - place[top]
        start = max(below, key=lambda n: np.dot(place[n] - place[start], up) / (np.linalg.norm(place[n] - place[start]) + 1e-9))
    line, seen = [start], {start}
    while True:
        step = [n for n in near[line[-1]] if row[n] == r and n not in seen]
        if not step:
            break
        if len(line) == 1:                      # the same way round every time
            step.sort(key=lambda n: (np.arctan2(place[n, 2], place[n, 0]) - np.arctan2(place[start, 2], place[start, 0]) + np.pi) % (2 * np.pi))
            step = step[::-1]
        line.append(step[0]); seen.add(step[0])
    assert len(line) == 192, (r, len(line))
    grid.append(line)
rows = grid[1::2]
if (len(grid) - 1) % 2 == 0:
    rows.append(grid[-1])
ids = [top] + [c for line in rows for c in line[::2]]
n, tris = 96, []
for c in range(n):
    tris.append((0, 1 + c, 1 + (c + 1) % n))
for r in range(len(rows) - 1):
    for c in range(n):
        a, b = 1 + r * n + c, 1 + r * n + (c + 1) % n
        tris += [(a, a + n, b), (b, a + n, b + n)]
tris = np.array(tris)
p, f = place[ids], facing[ids]
out = np.cross(p[tris[:, 1]] - p[tris[:, 0]], p[tris[:, 2]] - p[tris[:, 0]])
if (np.einsum('ij,ij->i', out, f[tris].mean(1)) > 0).mean() < .5:
    tris = tris[:, ::-1]                        # corners go anticlockwise seen from outside
corners = np.column_stack([p, f, sheet[ids, 1:2]]).astype('<f4')
target = Path(__file__).resolve().parents[1] / 'app/src/main/assets/ghost/sheet.bin'
target.parent.mkdir(parents=True, exist_ok=True)
target.write_bytes(b'GHO1' + struct.pack('<ii', len(corners), tris.size) + corners.tobytes() + tris.astype('<u2').tobytes())
print(len(corners), 'corners', len(tris), 'triangles', target.stat().st_size, 'bytes')

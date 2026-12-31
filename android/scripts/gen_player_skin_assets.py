import math, os, struct, json, io
from PIL import Image, ImageDraw, ImageFilter

ROOT = r'D:\gpui-probe\android\app\src\main\assets\skins'
D2 = os.path.join(ROOT, 'celadon_turntable')
D3 = os.path.join(ROOT, 'vinyl_3d')
os.makedirs(D2, exist_ok=True)
os.makedirs(D3, exist_ok=True)

def rounded_mask(size, radius):
    m = Image.new('L', (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    return m

# ---------- board.png ----------
S = 1024
board = Image.new('RGBA', (S, S), (0, 0, 0, 0))
shadow = Image.new('RGBA', (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(shadow)
d.rounded_rectangle([46, 62, 978, 986], radius=150, fill=(31, 66, 58, 70))
shadow = shadow.filter(ImageFilter.GaussianBlur(26))
board.alpha_composite(shadow)
panel = Image.new('RGBA', (S, S), (0, 0, 0, 0))
pd = ImageDraw.Draw(panel)
# vertical gradient fill
for y in range(S):
    t = y / (S - 1)
    r = int(242 - 18 * t); g = int(247 - 16 * t); b = int(241 - 17 * t)
    if 40 <= y <= 984:
        pass
grad = Image.new('RGBA', (S, S), (0, 0, 0, 0))
gd = ImageDraw.Draw(grad)
for y in range(40, 985):
    t = (y - 40) / 945
    c = (int(244 - 20 * t), int(248 - 17 * t), int(242 - 18 * t), 255)
    gd.line([(40, y), (984, y)], fill=c)
mask = rounded_mask(S, 150)
# inset panel margin 40 by using mask on a smaller? draw rect 40..984 with rounded mask 150 by resizing/cropping
mask2 = Image.new('L', (S, S), 0)
ImageDraw.Draw(mask2).rounded_rectangle([40, 40, 984, 984], radius=150, fill=255)
board.paste(grad, (0, 0), mask2)
# subtle inner white top-left rim + bottom edge
rim = Image.new('RGBA', (S, S), (0, 0, 0, 0))
rd = ImageDraw.Draw(rim)
rd.rounded_rectangle([42, 42, 982, 982], radius=148, outline=(255, 255, 255, 150), width=3)
board.alpha_composite(rim)
inner = Image.new('RGBA', (S, S), (0, 0, 0, 0))
idraw = ImageDraw.Draw(inner)
idraw.rounded_rectangle([50, 50, 974, 974], radius=142, outline=(174, 195, 185, 60), width=3)
board.alpha_composite(inner)

# platter recess shadow centered at (486, 512) radius 338
recess = Image.new('RGBA', (S, S), (0, 0, 0, 0))
rc = ImageDraw.Draw(recess)
rc.ellipse([486 - 338, 512 - 338, 486 + 338, 512 + 338], fill=(31, 66, 58, 34))
recess = recess.filter(ImageFilter.GaussianBlur(22))
board.alpha_composite(recess)
recess2 = Image.new('RGBA', (S, S), (0, 0, 0, 0))
rc2 = ImageDraw.Draw(recess2)
rc2.ellipse([486 - 318, 512 - 318, 486 + 318, 512 + 318], fill=(247, 251, 246, 255), outline=(150, 176, 166, 120), width=4)
board.alpha_composite(recess2)
# tiny decorative corner marks + knob plate at bottom right around (0.78, .82) -> local ~ (770, 805)
deco = ImageDraw.Draw(board)
deco.ellipse([770 - 64, 824 - 64, 770 + 64, 824 + 64], fill=(225, 235, 228, 255), outline=(164, 185, 176, 150), width=3)
deco.ellipse([770 - 40, 824 - 40, 770 + 40, 824 + 40], fill=(212, 226, 218, 255))
board.save(os.path.join(D2, 'board.png'))

# ---------- disc.png ----------
S = 1024
disc = Image.new('RGBA', (S, S), (0, 0, 0, 0))
cx = cy = 512
R = 496
# radial-ish base: concentric rings for smooth gradient
px = disc.load()
for y in range(S):
    for x in range(S):
        dx = x - cx; dy = y - cy
        r = math.hypot(dx, dy)
        if r > R:
            continue
        t = r / R
        # base celadon deep teal with radial falloff
        c = 0.5 + 0.5 * math.cos(t * math.pi)
        rr = int(28 + 22 * c)
        gg = int(86 + 44 * c)
        bb = int(76 + 38 * c)
        # grooves
        groove = 0.92 + 0.08 * math.cos(r * 0.43)
        # faint angular sheen
        ang = math.atan2(dy, dx)
        sheen = 0.5 + 0.5 * math.cos(ang * 2 + 0.6)
        rr = int(rr * groove + 12 * sheen * (0.2 + 0.8 * t))
        gg = int(gg * groove + 16 * sheen * (0.2 + 0.8 * t))
        bb = int(bb * groove + 12 * sheen * (0.2 + 0.8 * t))
        # outer rim
        if r > R - 10:
            rr, gg, bb = 58, 128, 112
        elif r > R - 18:
            rr, gg, bb = 25, 76, 66
        px[x, y] = (min(rr, 255), min(gg, 255), min(bb, 255), 255)
# label ring (cream) around center, outer radius 250 inner 212
dl = ImageDraw.Draw(disc)
dl.ellipse([cx - 256, cy - 256, cx + 256, cy + 256], fill=(224, 234, 224, 255))
dl.ellipse([cx - 230, cy - 230, cx + 230, cy + 230], fill=(247, 249, 242, 255))
dl.ellipse([cx - 206, cy - 206, cx + 206, cy + 206], fill=(25, 73, 64, 255))
# groove circles subtle
ring = Image.new('RGBA', (S, S), (0, 0, 0, 0))
rd = ImageDraw.Draw(ring)
for k in range(9):
    rad = 300 + k * 22
    rd.ellipse([cx - rad, cy - rad, cx + rad, cy + rad], outline=(255, 255, 255, 20 if k % 2 == 0 else 10), width=2)
disc.alpha_composite(ring)
disc.save(os.path.join(D2, 'disc.png'))

# ---------- disc_light.png ----------
light = Image.new('RGBA', (S, S), (0, 0, 0, 0))
ld = ImageDraw.Draw(light)
ld.arc([cx - 486, cy - 486, cx + 486, cy + 486], start=200, end=320, fill=(255, 255, 255, 120), width=10)
ld.arc([cx - 476, cy - 476, cx + 476, cy + 476], start=20, end=80, fill=(255, 255, 255, 55), width=5)
# soft diagonal gloss
gloss = Image.new('RGBA', (S, S), (0, 0, 0, 0))
gd = ImageDraw.Draw(gloss)
gd.polygon([(200, 150), (470, 150), (330, 760), (90, 760)], fill=(255, 255, 255, 32))
gloss = gloss.filter(ImageFilter.GaussianBlur(70))
maskd = Image.new('L', (S, S), 0)
ImageDraw.Draw(maskd).ellipse([cx - R, cy - R, cx + R, cy + R], fill=255)
gloss.putalpha(Image.composite(gloss.getchannel('A'), Image.new('L', (S, S), 0), maskd))
light.alpha_composite(gloss)
light.putalpha(Image.composite(light.getchannel('A'), Image.new('L', (S, S), 0), maskd))
light.save(os.path.join(D2, 'disc_light.png'))

# ---------- hub.png (256) ----------
H = 256
hub = Image.new('RGBA', (H, H), (0, 0, 0, 0))
hs = Image.new('RGBA', (H, H), (0, 0, 0, 0))
ImageDraw.Draw(hs).ellipse([36, 48, 224, 236], fill=(20, 50, 44, 80))
hs = hs.filter(ImageFilter.GaussianBlur(12))
hub.alpha_composite(hs)
hd = ImageDraw.Draw(hub)
hd.ellipse([34, 30, 222, 218], fill=(248, 250, 244, 255), outline=(196, 211, 203, 255), width=5)
hd.ellipse([54, 50, 202, 198], fill=(235, 242, 235, 255))
hd.ellipse([104, 100, 152, 148], fill=(50, 79, 70, 255))
hd.arc([58, 54, 198, 194], start=200, end=280, fill=(255, 255, 255, 200), width=7)
hub.save(os.path.join(D2, 'hub.png'))

# ---------- tonearm.png 512x1024 ----------
W, H = 512, 1024
arm = Image.new('RGBA', (W, H), (0, 0, 0, 0))
pivot = (318, 92)
elbow = (232, 410)
needle = (118, 690)
# shadow layer
ash = Image.new('RGBA', (W, H), (0, 0, 0, 0))
ad = ImageDraw.Draw(ash)
def thick_line(dr, pts, width, fill):
    for i in range(len(pts) - 1):
        dr.line([pts[i], pts[i + 1]], fill=fill, width=width)
    for p in pts:
        r = width // 2
        dr.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=fill)
thick_line(ad, [pivot, elbow, needle], 34, (34, 60, 52, 72))
ad.ellipse([pivot[0] - 88, pivot[1] - 88, pivot[0] + 88, pivot[1] + 88], fill=(34, 60, 52, 72))
ash = ash.filter(ImageFilter.GaussianBlur(18))
# offset shadow
ash = ash.transform((W, H), Image.AFFINE, (1, 0, 10, 0, 1, 18))
arm.alpha_composite(ash)
ad2 = ImageDraw.Draw(arm)
# rod base dark outline then cream body
thick_line(ad2, [pivot, elbow, needle], 40, (176, 192, 182, 255))
thick_line(ad2, [pivot, elbow, needle], 30, (243, 247, 240, 255))
# highlight strip along one side
thick_line(ad2, [(pivot[0] - 6, pivot[1]), (elbow[0] - 6, elbow[1] - 8), (needle[0] - 5, needle[1] - 6)], 7, (255, 255, 255, 210))
# pivot housing
ad2.ellipse([pivot[0] - 80, pivot[1] - 80, pivot[0] + 80, pivot[1] + 80], fill=(213, 227, 218, 255), outline=(150, 177, 164, 255), width=6)
ad2.ellipse([pivot[0] - 54, pivot[1] - 54, pivot[0] + 54, pivot[1] + 54], fill=(247, 250, 244, 255), outline=(180, 199, 188, 255), width=4)
ad2.ellipse([pivot[0] - 16, pivot[1] - 16, pivot[0] + 16, pivot[1] + 16], fill=(84, 122, 108, 255))
ad2.arc([pivot[0] - 70, pivot[1] - 70, pivot[0] + 70, pivot[1] + 70], start=205, end=290, fill=(255, 255, 255, 235), width=8)
# cartridge / headshell at needle, angled along arm direction
ang = math.atan2(needle[1] - elbow[1], needle[0] - elbow[0])
# rounded rectangle rotated around needle
head = Image.new('RGBA', (220, 150), (0, 0, 0, 0))
hd2 = ImageDraw.Draw(head)
hd2.rounded_rectangle([18, 26, 202, 124], radius=42, fill=(242, 247, 240, 255), outline=(156, 181, 169, 255), width=5)
hd2.rounded_rectangle([40, 42, 120, 108], radius=30, fill=(226, 236, 229, 255))
hd2.ellipse([150, 58, 182, 90], fill=(94, 130, 116, 255))
head = head.rotate(-math.degrees(ang) + 90, resample=Image.BICUBIC, expand=True)
hx = int(needle[0] - head.width * 0.55)
hy = int(needle[1] - head.height * 0.42)
arm.alpha_composite(head, (max(0, hx), max(0, hy)))
# stylus tip
ad2 = ImageDraw.Draw(arm)
ad2.ellipse([needle[0] - 12, needle[1] - 12, needle[0] + 12, needle[1] + 12], fill=(58, 88, 78, 255))
arm.save(os.path.join(D2, 'tonearm.png'))

# ---------- 3D model texture + GLB ----------
T = 512
tex = Image.new('RGBA', (T, T), (0, 0, 0, 0))
tp = tex.load()
cx = cy = T // 2
for y in range(T):
    for x in range(T):
        dx = x - cx; dy = y - cy
        r = math.hypot(dx, dy) / (T / 2)
        if r > 1.0:
            tp[x, y] = (0, 0, 0, 0)
            continue
        if r < 0.30:
            # center label warm cream with deep ring
            col = (236, 225, 202)
            if r > 0.26:
                col = (38, 66, 62)
            tp[x, y] = (*col, 255)
        else:
            groove = 0.88 + 0.12 * math.cos(r * 130)
            sheen = 0.5 + 0.5 * math.cos(math.atan2(dy, dx) * 2 + 0.7)
            base = (44, 98, 90)
            col = tuple(int(c * groove + 26 * sheen * r) for c in base)
            tp[x, y] = (min(col[0], 255), min(col[1], 255), min(col[2], 255), 255)
td = ImageDraw.Draw(tex)
td.ellipse([cx - 125, cy - 125, cx + 125, cy + 125], outline=(245, 235, 214), width=8)
td.ellipse([cx - 28, cy - 28, cx + 28, cy + 28], fill=(22, 42, 38, 255))
tex.save(os.path.join(D3, 'disc_tex.png'))

# Build cylinder GLB: radius 0.48, z in [-0.03, 0.03], axis Z, front face is +Z
segs = 72
positions = []
normals = []
uvs = []
indices = []
R0 = 0.48
Z0, Z1 = -0.03, 0.03

def add_vertex(p, n, u, v):
    positions.extend([p[0], p[1], p[2]])
    normals.extend([n[0], n[1], n[2]])
    uvs.extend([u, v])
    return len(positions) // 3 - 1

# front (+Z) and back (-Z) caps: center + ring
for z, nz, flip in [(Z1, 1.0, False), (Z0, -1.0, True)]:
    cidx = add_vertex((0, 0, z), (0, 0, nz), 0.5, 0.5)
    ring_start = len(positions) // 3
    for i in range(segs):
        a = 2 * math.pi * i / segs
        x = R0 * math.cos(a); y = R0 * math.sin(a)
        u = 0.5 + 0.5 * math.cos(a); v = 0.5 - 0.5 * math.sin(a)
        add_vertex((x, y, z), (0, 0, nz), u, v)
    for i in range(segs):
        a = ring_start + i; b = ring_start + (i + 1) % segs
        if flip:
            indices.extend([cidx, b, a])
        else:
            indices.extend([cidx, a, b])
# side wall
wall_start = len(positions) // 3
for i in range(segs):
    a = 2 * math.pi * i / segs
    x = R0 * math.cos(a); y = R0 * math.sin(a)
    nx, ny = math.cos(a), math.sin(a)
    # 4 vertices per segment (two triangles)
    add_vertex((x, y, Z0), (nx, ny, 0), i / segs, 0)
    add_vertex((x, y, Z1), (nx, ny, 0), i / segs, 1)
for i in range(segs):
    a = wall_start + i * 2; b = a + 1
    c = wall_start + ((i + 1) % segs) * 2; d = c + 1
    indices.extend([a, c, b, b, c, d])

pos_arr = struct.pack('<%df' % len(positions), *positions)
nrm_arr = struct.pack('<%df' % len(normals), *normals)
uv_arr = struct.pack('<%df' % len(uvs), *uvs)
idx_arr = struct.pack('<%dH' % len(indices), *indices)

def pad4(b):
    return b + b'\x00' * ((4 - len(b) % 4) % 4)

tex_bytes = open(os.path.join(D3, 'disc_tex.png'), 'rb').read()
chunks = [pad4(pos_arr), pad4(nrm_arr), pad4(uv_arr), pad4(idx_arr), pad4(tex_bytes)]
offsets = []
cur = 0
for c in chunks:
    offsets.append(cur)
    cur += len(c)
bin_blob = b''.join(chunks)

minp = [min(positions[i::3]) for i in range(3)]
maxp = [max(positions[i::3]) for i in range(3)]
minu = 0; maxu = 1

gltf = {
    'asset': {'version': '2.0', 'generator': 'myt-skin-gen'},
    'scene': 0,
    'scenes': [{'nodes': [0]}],
    'nodes': [{'mesh': 0}],
    'meshes': [{'primitives': [{
        'attributes': {'POSITION': 0, 'NORMAL': 1, 'TEXCOORD_0': 2},
        'indices': 3, 'material': 0, 'mode': 4
    }]}],
    'materials': [{
        'pbrMetallicRoughness': {
            'baseColorFactor': [1.0, 1.0, 1.0, 1.0],
            'baseColorTexture': {'index': 0},
            'metallicFactor': 0.25,
            'roughnessFactor': 0.55
        },
        'doubleSided': True
    }],
    'textures': [{'source': 0, 'sampler': 0}],
    'samplers': [{'magFilter': 9729, 'minFilter': 9987, 'wrapS': 33071, 'wrapT': 33071}],
    'images': [{'bufferView': 4, 'mimeType': 'image/png'}],
    'buffers': [{'byteLength': len(bin_blob)}],
    'bufferViews': [
        {'buffer': 0, 'byteOffset': offsets[0], 'byteLength': len(pos_arr), 'target': 34962},
        {'buffer': 0, 'byteOffset': offsets[1], 'byteLength': len(nrm_arr), 'target': 34962},
        {'buffer': 0, 'byteOffset': offsets[2], 'byteLength': len(uv_arr), 'target': 34962},
        {'buffer': 0, 'byteOffset': offsets[3], 'byteLength': len(idx_arr), 'target': 34963},
        {'buffer': 0, 'byteOffset': offsets[4], 'byteLength': len(tex_bytes)},
    ],
    'accessors': [
        {'bufferView': 0, 'componentType': 5126, 'count': len(positions) // 3, 'type': 'VEC3', 'min': minp, 'max': maxp},
        {'bufferView': 1, 'componentType': 5126, 'count': len(normals) // 3, 'type': 'VEC3'},
        {'bufferView': 2, 'componentType': 5126, 'count': len(uvs) // 2, 'type': 'VEC2'},
        {'bufferView': 3, 'componentType': 5123, 'count': len(indices), 'type': 'SCALAR'},
    ],
}
json_bytes = json.dumps(gltf, separators=(',', ':')).encode('utf-8')
json_bytes = pad4(json_bytes)
# json chunk padded with spaces
json_padded = json_bytes[:-4] + b'    ' if len(json_bytes) % 4 == 0 else json_bytes
# ensure spaces padding
padlen = (4 - len(json_bytes) % 4) % 4
json_bytes = json.dumps(gltf, separators=(',', ':')).encode('utf-8')
json_pad = json_bytes + b' ' * ((4 - len(json_bytes) % 4) % 4)
bin_pad = bin_blob + b'\x00' * ((4 - len(bin_blob) % 4) % 4)
total = 12 + 8 + len(json_pad) + 8 + len(bin_pad)
glb = struct.pack('<4sII', b'glTF', 2, total)
glb += struct.pack('<I4s', len(json_pad), b'JSON') + json_pad
glb += struct.pack('<I4s', len(bin_pad), b'BIN\x00') + bin_pad
open(os.path.join(D3, 'vinyl3d.glb'), 'wb').write(glb)
print('generated', os.listdir(D2), os.listdir(D3), len(glb))

"""Export the Blockbench free-format hose in model pixels, with switchable OBJ groups."""
from base64 import b64decode
from json import loads
from math import cos, sin, radians, hypot
from pathlib import Path

root = Path(__file__).resolve().parent
assets = root.parent / "src/main/resources/assets/kuayue"
folder = assets / "models/block/fittings"
model = loads((root / "通用风管.bbmodel").read_text(encoding="utf-8"))
parts = model["elements"]
texture = assets / "textures/block/fittings/air_hose.png"
texture.parent.mkdir(parents=True, exist_ok=True)
texture.write_bytes(b64decode(model["textures"][0]["source"].split(",")[1]))
(folder / "angle_cock.mtl").write_text("newmtl hose\nmap_Kd kuayue:block/fittings/air_hose\n")

vertices, coords, faces = {}, {}, []


def rotate(point, origin, angles):
    x, y, z = [v - o for v, o in zip(point, origin)]
    a, b, c = map(radians, angles)
    y, z = y*cos(a) - z*sin(a), z*cos(a) + y*sin(a)
    x, z = x*cos(b) + z*sin(b), z*cos(b) - x*sin(b)
    x, y = x*cos(c) - y*sin(c), y*cos(c) + x*sin(c)
    return tuple(v + o for v, o in zip((x, y, z), origin))


def group(name):
    faces.extend(["", "o " + name, "usemtl hose"])


def quad(points, uv):
    indices = []
    for point, (u, v) in zip(points, uv):
        key = tuple(round(p/16, 7) for p in point)
        i = vertices.setdefault(key, len(vertices)+1)
        j = coords.setdefault((round(u/16, 7), round(1-v/16, 7)), len(coords)+1)
        indices.append(f"{i}/{j}")
    faces.append("f " + " ".join(indices))


def cube(i, transform=None):
    e = parts[i]
    for name, order in dict(north="6402", south="3157", west="2013",
                            east="7546", up="2376", down="1045").items():
        # Bit 2 selects high X, bit 1 high Y and bit 0 high Z.
        points = []
        for c in order:
            p = [e["to" if int(c) & (4 >> k) else "from"][k] for k in range(3)]
            p = rotate(p, e["origin"], e.get("rotation", (0, 0, 0)))
            points.append(transform(p) if transform else p)
        f = e["faces"][name]
        u, v, r, b = f["uv"]
        uv = [(u, v), (u, b), (r, b), (r, v)]
        n = f.get("rotation", 0)//90
        quad(points, uv[n:]+uv[:n])


group("body")
for i in (0, 1, 3):
    cube(i)
group("open")
cube(2)
group("closed")
cube(2, lambda p: rotate(p, (8, 9, 14.5), (0, -90, 0)))
group("free")
for i in (4, 5, 6):
    cube(i)
mesh = parts[7]
for face in mesh["faces"].values():
    keys = face["vertices"]
    points = []
    for k in keys:
        p = tuple(a+b for a,b in zip(mesh["vertices"][k], mesh["origin"]))
        points.append(rotate(p, mesh["origin"], mesh["rotation"]))
    quad(points, [face["uv"][k] for k in keys])

# Same rings as FlexibleLinkRenderer for a pair occupying a single block.
group("bridge")
half, ferrule, drop = 4.6, .8, 3.85
run = half - ferrule
for side in (1, -1):
    previous = None
    for z, y, dy, dz in [(half, 0, .73, .68), (half-.27*run, -.315*drop, .855, .52),
                         (half-.555*run, -.765*drop, .77, .64),
                         (ferrule+.12*run, -.987*drop, .29, .956), (ferrule, -drop, 0, 1)]:
        r = .625 / hypot(dy, dz)
        ring = [(8 + side*x*.625, 7.1 + y + h*dz*r, 8 + side*(z-h*dy*r))
                for x,h in [(1,-1),(-1,-1),(-1,1),(1,1)]]
        if previous:
            for i in range(4):
                j = (i+1)%4
                quad([previous[i], previous[j], ring[j], ring[i]],
                     [(4.4, 8), (5.6, 8), (5.6, 9.25), (4.4, 9.25)])
        previous = ring

# Straighten the two terminal castings so their mating faces touch in the middle.
group("knuckle")
for side in (1, -1):
    for i in (4, 5, 6):
        def joint(p):
            x, y, z = (a-b for a,b in zip(p, (11.4, -1.25, 10.35)))
            x, y, z = rotate((x, y, z), (0,0,0), (0,0,-42.31723))
            x, y, z = rotate((x, y, z), (0,0,0), (0,-33.56919,0))
            return 8+side*x, 3.25-z, 8+side*(.85+y)
        cube(i, joint)

obj = ["# Generated from 通用风管.bbmodel by design/export_hose.py", "mtllib angle_cock.mtl"]
for tag, data in [("v", vertices), ("vt", coords)]:
    obj.extend(tag+" "+" ".join(f"{v:g}" for v in row) for row in data)
(folder / "angle_cock.obj").write_text("\n".join(obj + faces)+"\n", encoding="utf-8")

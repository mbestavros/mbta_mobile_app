"""Counts instances of classes and prints the shortest GC root path to each instance.

Usage: python3 -I hprof_paths.py <converted.hprof> <class-substring>[,<class-substring>...] <path-class-substring>
Reads a J2SE-format HPROF (run hprof-conv on Android dumps first).
"""
import struct
import sys
from collections import Counter, deque

path, wanted, path_class = sys.argv[1], sys.argv[2].split(","), sys.argv[3]
data = open(path, "rb").read()
end = data.index(b"\0")
pos = end + 1
id_size = struct.unpack(">I", data[pos:pos + 4])[0]
pos += 4 + 8
assert id_size in (4, 8)
idfmt = ">I" if id_size == 4 else ">Q"


def rid(p):
    return struct.unpack(idfmt, data[p:p + id_size])[0]


SIZES = {2: id_size, 4: 1, 5: 2, 6: 4, 7: 8, 8: 1, 9: 2, 10: 4, 11: 8}
strings = {}
class_names = {}  # class id -> name
class_super = {}
class_fields = {}  # class id -> [(name, type)]
class_statics = {}  # class id -> [(name, obj id)]
instances = {}  # obj id -> (class id, offset, length)
obj_arrays = {}  # obj id -> (class id, offset, count)
roots = []  # (obj id, kind)

n = len(data)
while pos < n:
    tag = data[pos]
    length = struct.unpack(">I", data[pos + 5:pos + 9])[0]
    body = pos + 9
    pos = body + length
    if tag == 0x01:
        strings[rid(body)] = data[body + id_size:body + length].decode("utf-8", "replace")
    elif tag == 0x02:
        cid = rid(body + 4)
        class_names[cid] = rid(body + 8 + id_size)
    elif tag in (0x0C, 0x1C):
        p = body
        while p < pos:
            sub = data[p]
            p += 1
            if sub == 0xFF:
                roots.append((rid(p), "unknown")); p += id_size
            elif sub == 0x01:
                roots.append((rid(p), "jni_global")); p += 2 * id_size
            elif sub == 0x02:
                roots.append((rid(p), "jni_local")); p += id_size + 8
            elif sub == 0x03:
                roots.append((rid(p), "java_frame")); p += id_size + 8
            elif sub == 0x04:
                roots.append((rid(p), "native_stack")); p += id_size + 4
            elif sub == 0x05:
                roots.append((rid(p), "sticky_class")); p += id_size
            elif sub == 0x06:
                roots.append((rid(p), "thread_block")); p += id_size + 4
            elif sub == 0x07:
                roots.append((rid(p), "monitor")); p += id_size
            elif sub == 0x08:
                roots.append((rid(p), "thread")); p += id_size + 8
            elif sub == 0x20:
                cid = rid(p)
                class_super[cid] = rid(p + 4 + id_size)
                p += 4 + 7 * id_size + 4
                (cp,) = struct.unpack(">H", data[p:p + 2]); p += 2
                for _ in range(cp):
                    t = data[p + 2]; p += 3 + SIZES[t]
                (sc,) = struct.unpack(">H", data[p:p + 2]); p += 2
                statics = []
                for _ in range(sc):
                    name = rid(p); t = data[p + id_size]; p += id_size + 1
                    if t == 2:
                        statics.append((name, rid(p)))
                    p += SIZES[t]
                class_statics[cid] = statics
                (fc,) = struct.unpack(">H", data[p:p + 2]); p += 2
                fields = []
                for _ in range(fc):
                    fields.append((rid(p), data[p + id_size])); p += id_size + 1
                class_fields[cid] = fields
            elif sub == 0x21:
                oid = rid(p); cid = rid(p + id_size + 4)
                (ln,) = struct.unpack(">I", data[p + 2 * id_size + 4:p + 2 * id_size + 8])
                start = p + 2 * id_size + 8
                instances[oid] = (cid, start, ln)
                p = start + ln
            elif sub == 0x22:
                oid = rid(p)
                (cnt,) = struct.unpack(">I", data[p + id_size + 4:p + id_size + 8])
                cid = rid(p + id_size + 8)
                start = p + 2 * id_size + 8
                obj_arrays[oid] = (cid, start, cnt)
                p = start + cnt * id_size
            elif sub == 0x23:
                (cnt,) = struct.unpack(">I", data[p + id_size + 4:p + id_size + 8])
                t = data[p + id_size + 8]
                p += id_size + 9 + cnt * SIZES[t]
            else:
                raise SystemExit(f"unknown heap sub-record {sub:#x} at {p - 1}")


def cname(cid):
    return strings.get(class_names.get(cid), f"?{cid:x}")


layout_cache = {}


def layout(cid):
    """Instance fields in dump order: the class's own, then its superclasses'."""
    if cid in layout_cache:
        return layout_cache[cid]
    out = []
    c = cid
    while c:
        out.extend((strings.get(nm, "?"), t) for nm, t in class_fields.get(c, []))
        c = class_super.get(c, 0)
    layout_cache[cid] = out
    return out


def refs(oid):
    if oid in instances:
        cid, start, _ = instances[oid]
        p = start
        for name, t in layout(cid):
            if t == 2:
                v = rid(p)
                if v:
                    yield name, v
            p += SIZES[t]
    elif oid in obj_arrays:
        _, start, cnt = obj_arrays[oid]
        for i in range(cnt):
            v = rid(start + i * id_size)
            if v:
                yield f"[{i}]", v
    elif oid in class_statics:
        for nm, v in class_statics[oid]:
            if v:
                yield "static " + strings.get(nm, "?"), v


def type_of(oid):
    if oid in instances:
        return cname(instances[oid][0])
    if oid in obj_arrays:
        return cname(obj_arrays[oid][0]) + "[]"
    if oid in class_names:
        return "class " + cname(oid)
    return "?"


counts = Counter()
for oid, (cid, _, _) in instances.items():
    nm = cname(cid)
    for w in wanted:
        if w in nm:
            counts[nm] += 1
for nm, c in sorted(counts.items()):
    print(f"{c:5d}  {nm}")

# BFS from the roots, skipping weak, soft and phantom references' referent fields.
parent = {}
queue = deque()
for oid, kind in roots:
    if oid not in parent:
        parent[oid] = (None, kind)
        queue.append(oid)
# Classes are reachable through their static fields.
for cid in class_statics:
    if cid not in parent:
        parent[cid] = (None, "class")
        queue.append(cid)
weak = ("java.lang.ref.Reference", "java.lang.ref.WeakReference", "java.lang.ref.SoftReference",
        "java.lang.ref.PhantomReference", "java.lang.ref.FinalizerReference", "sun.misc.Cleaner")
while queue:
    o = queue.popleft()
    for name, v in refs(o):
        if name == "referent":
            continue
        if v not in parent and (v in instances or v in obj_arrays):
            parent[v] = (o, name)
            queue.append(v)

targets = [o for o, (cid, _, _) in instances.items() if path_class in cname(cid)]
print(f"\n{len(targets)} instances of *{path_class}*; reachable: {sum(1 for t in targets if t in parent)}")
for t in targets:
    if t not in parent:
        continue
    chain = []
    o = t
    while o is not None:
        prev, via = parent[o]
        chain.append(f"{type_of(o)}  <-{via}")
        o = prev
    print("\n--- " + f"{t:x}")
    for line in reversed(chain[-30:]):
        print("  " + line)

"""Speed profile: which code runs at start and in lists, so Android compiles it ahead (faster first opens after an update).

1. Use the installed release app for a while, then:
   adb shell cmd package dump-profiles --dump-classes-and-methods com.conuse.app
   adb shell cat /data/misc/profman/com.conuse.app-primary.prof.txt > dump.txt
2. python make_baseline_profile.py dump.txt <mapping.txt of exactly that build>
   -> TMessagesProj_App/src/main/baseline-prof.txt (original names; the release build renames them again)
"""
import os, re, sys

PRIM = {'void': 'V', 'int': 'I', 'long': 'J', 'boolean': 'Z', 'byte': 'B', 'char': 'C', 'short': 'S', 'float': 'F', 'double': 'D'}


def desc(t, names):
    arr = 0
    while t.endswith('[]'):
        t, arr = t[:-2], arr + 1
    return '[' * arr + (PRIM.get(t) or 'L' + names.get(t, t).replace('.', '/') + ';')


def main(dump, mapping):
    to_obf, to_orig, blocks, cur = {}, {}, {}, None
    for line in open(mapping, encoding='utf-8'):
        if line.startswith('#') or line.lstrip().startswith('#'):
            continue
        if not line[0].isspace():
            a, b = line.rstrip().rstrip(':').split(' -> ')
            to_obf[a], to_orig[b] = b, a
            cur = blocks.setdefault(b, [])
        elif '(' in line:
            cur.append(line.strip())
    methods = {}

    def load(obf):
        out, last = {}, {}
        for l in blocks.get(obf, ()):
            m = re.match(r'(?:(\d+:\d+):)?(\S+) ([^\s(]+)\(([^)]*)\)\S* -> (\S+)$', l)
            if m:
                rng, ret, name, args, new = m.groups()
                last[(rng or l, new)] = (ret, name, args)  # inlined frames first, the real method last
        for (_, new), (ret, name, args) in last.items():
            a = [x for x in args.split(',') if x]
            key = new + '(' + ''.join(desc(x, to_obf) for x in a) + ')' + desc(ret, to_obf)
            owner = to_orig[obf]
            if '.' in name:
                owner, name = name.rsplit('.', 1)
            out[key] = 'L' + owner.replace('.', '/') + ';->' + name + '(' + ''.join(desc(x, {}) for x in a) + ')' + desc(ret, {})
        return out

    out, lost = [], 0
    for line in open(dump, encoding='utf-8'):
        line = line.strip()
        m = re.match(r'([HSP]*)(\[*)L([^;]+);(?:->(.+))?$', line)
        if not m or m.group(2):
            continue
        flags, _, cls, method = m.groups()
        obf = cls.replace('/', '.')
        orig = to_orig.get(obf, obf)
        if 'Lambda' in orig or '$$' in orig:
            continue  # made by the compiler, named anew in every build
        if flags == 'P':
            continue  # ran once some time later: not worth compiling
        if not method:
            out.append('L' + orig.replace('.', '/') + ';')
            continue
        if obf not in methods:
            methods[obf] = load(obf)
        full = methods[obf].get(method.split('+')[0])
        if full is None:
            if obf != orig:
                lost += 1
                continue
            full = 'L' + cls + ';->' + method.split('+')[0]
        if 'lambda$' in full or 'access$' in full:
            continue
        out.append(flags + full)
    out = sorted(set(out))
    target = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'TMessagesProj_App', 'src', 'main', 'baseline-prof.txt')
    with open(target, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(out) + '\n')
    print(len(out), 'rules,', lost, 'without a name,', os.path.getsize(target) // 1024, 'KB')


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])

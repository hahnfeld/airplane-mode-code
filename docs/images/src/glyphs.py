import glob, json, os, re, sys
d, out = sys.argv[1], sys.argv[2]
g = {}
for f in sorted(glob.glob(os.path.join(d, 'ic_*.xml'))):
    n = os.path.basename(f)[3:-4]
    if n.startswith('launcher'):
        continue
    g[n] = re.search(r'pathData="([^"]*)"', open(f).read()).group(1)
open(out, 'w').write('const G=' + json.dumps(g, indent=1) + ';\n')

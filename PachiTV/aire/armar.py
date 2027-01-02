"""Arma app/src/pachi/assets/aires.bin: qué modelo de aire manda cada código infrarrojo.

Ziota lo usa para reconocer el aire por los botones que ya aprendió el BroadLink (Aire.kt). No lleva los códigos: los del
modelo encontrado se bajan después, de la misma versión de SmartIR (licencia MIT).

  git clone https://github.com/smartHomeHub/SmartIR && git -C SmartIR checkout <VERSION de Aire.kt>
  python aire/armar.py SmartIR

Cada renglón del archivo, ordenado: 4 bytes de CRC-32 de la firma y 2 del número de modelo (todo de mayor a menor).
La firma tiene que salir igual acá y en Aire.firma().
"""
import base64, collections, glob, json, os, struct, sys, zlib

CORTE, SALTO, MINIMO, POR_FIRMA = 950, 2600, 40, 3

def tiempos(b):
    """De lo que guarda el BroadLink a microsegundos."""
    fin, i, r = min(len(b), 4 + (b[2] | b[3] << 8)), 4, []
    while i < fin:
        v = b[i]; i += 1
        if v == 0:
            if i + 1 >= fin: break
            v = b[i] << 8 | b[i + 1]; i += 2
        r.append(v * 8192 // 269)
    return r

def firma(t):
    """Cada tramo sin pausas largas, en cortos y largos; los repetidos cuentan una vez."""
    tramos, a = [], ''
    for x in t + [SALTO]:
        if x < SALTO: a += 'l' if x >= CORTE else 's'
        else:
            if len(a) >= MINIMO and a not in tramos: tramos.append(a)
            a = ''
    return '|'.join(tramos)

def hojas(x):
    for v in x.values():
        if isinstance(v, dict): yield from hojas(v)
        elif isinstance(v, str): yield v

def main(raiz):
    modelos = {}
    for f in glob.glob(os.path.join(raiz, 'codes/climate/*.json')):
        j = json.load(open(f, encoding='utf-8-sig'))
        if j['supportedController'] != 'Broadlink' or j['commandsEncoding'] != 'Base64' or not isinstance(j['commands'].get('cool'), dict): continue
        n, s = int(os.path.basename(f)[:-5]), set()
        for v in hojas(j['commands']):
            try: b = base64.b64decode(v)
            except ValueError: continue
            if len(b) > 20 and b[0] == 0x26:
                x = firma(tiempos(b))
                if x: s.add(zlib.crc32(x.encode()))
        if s: modelos[n] = s
    quien = collections.defaultdict(list)
    # Si varios mandan lo mismo, alcanza con los que más saben.
    for n in sorted(modelos, key=lambda n: (-len(modelos[n]), n)):
        for s in modelos[n]:
            if len(quien[s]) < POR_FIRMA: quien[s].append(n)
    filas = sorted((s, n) for s, l in quien.items() for n in l)
    salida = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../app/src/pachi/assets/aires.bin')
    with open(salida, 'wb') as f:
        for s, n in filas: f.write(struct.pack('>IH', s, n))
    print(len(modelos), 'modelos,', len(filas), 'renglones,', os.path.getsize(salida) // 1024, 'KB')

if __name__ == '__main__': main(sys.argv[1])

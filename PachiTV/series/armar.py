"""Arma la lista de series que Ziota puede recomendar (app/src/pachi/assets/series.bin).

Uso:  python3 armar.py [carpeta donde guardar lo bajado]
Tarda unos 5 minutos. Conviene correrlo de nuevo antes de cada versión, para sumar las series nuevas.

Los datos son de TVmaze (https://www.tvmaze.com/api), licencia CC BY-SA 4.0. Su índice está pensado para tener una copia
local; se baja a menos de 20 páginas cada 10 segundos, que es el tope que piden.

El archivo: "ZSE1", la fecha (aaaammdd) y la cantidad, y después una columna por dato: números de TVmaze (la distancia
al anterior), año desde 1900, nota por 10, qué tan conocida es (de 0 a 100) y géneros (un bit por cada uno de GENEROS).
"""
import datetime, gzip, json, os, struct, sys, tempfile, threading, time, urllib.error, urllib.request

# En el mismo orden que Recomendacion.GENEROS (sin «Todos»).
GENEROS = ['Drama', 'Comedy', 'Horror', 'Science-Fiction', 'Crime', 'Thriller', 'Action', 'Fantasy', 'Romance']
CAMPOS = ('id', 'type', 'genres', 'premiered', 'weight')
PASO = 0.62


def bajar(n):
    for _ in range(6):
        try:
            r = urllib.request.Request('https://api.tvmaze.com/shows?page=%d' % n,
                                       headers={'User-Agent': 'lista-de-series/1.0', 'Accept-Encoding': 'gzip'})
            with urllib.request.urlopen(r, timeout=40) as x:
                d = x.read()
                return json.loads(gzip.decompress(d) if x.headers.get('Content-Encoding') == 'gzip' else d)
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None  # se terminó
            time.sleep(5)
        except OSError:
            time.sleep(3)
    raise SystemExit('No se pudo bajar la página %d' % n)


def recorrer(carpeta):
    cerrojo, estado = threading.Lock(), {'sigue': 0, 'fin': 10 ** 9, 'ultimo': 0.0}

    def trabajar():
        while True:
            with cerrojo:
                n = estado['sigue']
                estado['sigue'] += 1
                time.sleep(max(0.0, estado['ultimo'] + PASO - time.time()))
                estado['ultimo'] = time.time()
            if n >= estado['fin']:
                return
            lista = bajar(n)
            if lista is None:
                estado['fin'] = min(estado['fin'], n)
                return
            with open(os.path.join(carpeta, '%03d.json' % n), 'w') as f:
                json.dump([{k: s.get(k) for k in CAMPOS} | {'r': (s.get('rating') or {}).get('average'), 'i': bool(s.get('image'))} for s in lista], f)

    hilos = [threading.Thread(target=trabajar) for _ in range(6)]
    for h in hilos: h.start()
    for h in hilos: h.join()


def sirve(s):
    return (s['type'] in ('Scripted', 'Animation', 'Documentary') and (s['r'] or 0) >= 6 and s['premiered'] and s['i']
            and 'Adult' not in (s['genres'] or []) and s['premiered'][:4] >= '1930')


def distancia(n):
    b = bytearray()
    while n > 127:
        b.append(n & 127 | 128)
        n >>= 7
    b.append(n)
    return bytes(b)


def main():
    carpeta = sys.argv[1] if len(sys.argv) > 1 else tempfile.mkdtemp()
    if not any(x.endswith('.json') for x in os.listdir(carpeta)):
        recorrer(carpeta)
    series = {}
    for n in sorted(os.listdir(carpeta)):
        if n.endswith('.json'):
            with open(os.path.join(carpeta, n)) as f:
                series.update({s['id']: s for s in json.load(f) if sirve(s)})
    lista = [series[i] for i in sorted(series)]
    if len(lista) < 5000:
        raise SystemExit('Solo %d series: algo salió mal, no se cambia nada' % len(lista))
    anterior, ids = 0, b''
    for s in lista:
        ids += distancia(s['id'] - anterior)
        anterior = s['id']
    datos = (b'ZSE1' + struct.pack('>ii', int(datetime.date.today().strftime('%Y%m%d')), len(lista)) + ids
             + bytes(int(s['premiered'][:4]) - 1900 for s in lista)
             + bytes(round(s['r'] * 10) for s in lista)
             + bytes(max(0, min(100, s['weight'] or 0)) for s in lista)
             + b''.join(struct.pack('>H', sum(1 << i for i, g in enumerate(GENEROS) if g in (s['genres'] or []))) for s in lista))
    salida = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'pachi', 'assets', 'series.bin')
    with open(salida, 'wb') as f:
        f.write(datos)
    print('%d series, %d KB (%d comprimidos)' % (len(lista), len(datos) // 1024, len(gzip.compress(datos)) // 1024))


main()

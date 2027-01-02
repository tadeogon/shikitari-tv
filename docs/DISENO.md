# Cómo se ven Ziota y la app del celular

Leer antes de cambiar algo de la pantalla. Vale para Ziota 2.0 y el instalador 5.0 (Solari queda con su diseño de siempre).

## La idea: una sola línea
El logo TF es un solo trazo, y ese trazo hace de todo. Es una línea de luz que:
- **marca lo elegido** en la tele y viaja de una cosa a otra (nunca se apaga en un lado y se prende en otro);
- **corre** por el borde de lo que está trabajando en el celular, y **se dibuja** para mostrar cuánto falta;
- dibuja el logo al prender la tele y al abrir la app del celular.

Todo lo demás se queda callado: negro, blanco y grises. Lo llamativo está en un solo lugar a la vez.

## Color
- El fondo manda: Prisma, Seda negra o Vino líquido, a la vista y sin nada encima. Cada uno le presta su luz a la línea (`Fondo.kt`).
- El color de una app (YouTube, Netflix…) aparece solo al elegirla o al abrirla.
- Negro puro (pantallas AMOLED). Sin degradés de adorno, soles, grillas ni resplandores sueltos.
- **Celular, «la luz de la tele»:** es un cuarto a oscuras y lo único que ilumina es la imagen de la tele. El resplandor,
  el borde de la superficie y la línea de abajo toman los colores de lo que se está viendo (`Luz.kt`).

## Letra
Zalando Sans en dos anchos: **Ancha** (Expanded) para la hora, los títulos y los números; **Texto** (SemiExpanded) para leer.
En la tele, nada más chico que 13. Sin rótulos en mayúsculas, sin puntos medios entre datos, sin flechitas en los botones.

## Movimiento
- Resortes (`Movimiento.kt`): se pueden cambiar de rumbo a mitad de camino, porque el control manda flechas muy rápido.
- Se mueve lo que responde a un botón. Quieta, Ziota no gasta nada.
- El Fire Stick y el Chromecast ponen el límite: nada de borrosos en vivo, y en cada cuadro la menor cantidad posible de
  imágenes grandes encimadas. El fondo se desenfoca como una cámara, con pasos preparados de antes: se ve uno por cuadro.
- El botón Inicio responde al soltarlo: Ziota sale antes de que se dibuje la pantalla de Google o de Amazon, y si ya está a
  la vista vuelve arriba en el acto.
- Con las animaciones apagadas en la tele o en el celular, todo cambia con fundidos cortos.

## Palabras
Español de acá, cortito, con «vos». Se dice «tele», no «TV». Un botón dice lo que hace («Instalar y dejar listo») y el aviso
de después usa la misma palabra. Los errores dicen qué pasó y qué hacer. Nada de comandos ni nombres internos a la vista
(`Textos.kt` los traduce).

## Medidas
| | Tele | Celular |
|---|---|---|
| Margen | 48 dp | 20 dp |
| Ficha | 132 × 74 (favoritas 150 × 84), radio 12 | dos por fila, radio 14 |
| Mínimo para tocar | — | 48 dp |

## De otros
- Letras: Zalando Sans, licencia OFL (`docs/licencias/zalando-sans-OFL.txt`).
- Íconos: Phosphor, licencia MIT (`docs/licencias/phosphor-iconos-MIT.txt`).
- Códigos de aires acondicionados: SmartIR, licencia MIT (`docs/licencias/smartir-MIT.txt`).
- Los logos de las apps son de sus dueños.

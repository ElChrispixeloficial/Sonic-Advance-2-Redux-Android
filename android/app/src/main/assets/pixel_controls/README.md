Pixel Art Controls

Documentación técnica de implementación

Proyecto: Sonic Advance 2 Redux Android
Tipo: Sistema de controles táctiles pixel art.

1. Objetivo

Este paquete contiene los recursos gráficos necesarios para sustituir los controles táctiles provisionales de la aplicación por controles pixel art personalizados.

La implementación debe conservar toda la funcionalidad del motor nativo y del sistema de entrada original.

2. Sistema de animación de tres estados

Cada botón utiliza tres imágenes PNG independientes:

- "Normal": estado cuando el botón no está siendo presionado.
- "Presionado": primera transición visual, con el cambio parcial de color.
- "Totalmente_Presionado": estado visual cuando el botón está completamente activado.

Comportamiento esperado

1. Al detectar el contacto, mostrar el estado intermedio.
2. Al mantener el contacto, mostrar el estado totalmente presionado.
3. Al liberar el contacto, regresar al estado normal.

La transición debe ser rápida y no introducir retrasos en la entrada del juego.

3. Sistema especial de la cruceta

La cruceta tiene un comportamiento diferente al resto de los botones.

Cada dirección debe funcionar y cambiar visualmente de manera independiente.

Ejemplos:

- ARRIBA: solamente la sección superior cambia de color.
- ABAJO: solamente la sección inferior cambia de color.
- IZQUIERDA: solamente la sección izquierda cambia de color.
- DERECHA: solamente la sección derecha cambia de color.

Las demás secciones deben permanecer en su estado normal.

Diagonales

El sistema debe admitir combinaciones simultáneas:

- ARRIBA + DERECHA.
- ARRIBA + IZQUIERDA.
- ABAJO + DERECHA.
- ABAJO + IZQUIERDA.

Cada sección activa debe mostrar su correspondiente estado visual sin iluminar las secciones inactivas.

No debe tratarse la cruceta como un único botón.

4. Multitáctil

La aplicación debe permitir presionar varios controles simultáneamente.

Ejemplos:

- Cruceta + A.
- Cruceta + B.
- ARRIBA + A + B.
- Diagonal + A + B.

Cada contacto debe mantener su propio estado y liberarse independientemente.

No se debe cancelar una pulsación cuando otro dedo toca un control diferente.

5. Integración con el motor nativo

Los cambios visuales no deben modificar el funcionamiento de las entradas originales.

Requisitos:

- Conservar los eventos de entrada del motor.
- Mantener las coordenadas y zonas táctiles correctamente alineadas.
- No introducir retrasos por las animaciones.
- Garantizar la compatibilidad con SDL2 y JNI.
- Mantener el funcionamiento de ARM64.

6. Requisitos gráficos

- Mantener los PNG originales.
- Conservar la transparencia.
- No aplicar filtros de suavizado.
- Utilizar escalado Nearest Neighbor.
- Evitar deformaciones y cambios de proporción.
- Mantener una buena legibilidad en diferentes resoluciones.

7. Pruebas obligatorias

Antes de considerar terminada la integración, comprobar:

1. Los tres estados de cada botón.
2. La liberación correcta de los botones.
3. Las cuatro direcciones de la cruceta.
4. Las cuatro diagonales.
5. El multitáctil.
6. La combinación de cruceta y botones.
7. La respuesta inmediata de los controles.
8. La compatibilidad con el motor nativo.

8. Restricción importante

No reemplazar, eliminar ni reescribir innecesariamente el sistema de entrada del juego.

El objetivo es modernizar la presentación visual de los controles sin perjudicar el funcionamiento del port nativo.

Resultado esperado: controles táctiles pixel art con animaciones de tres estados, cruceta direccional independiente y soporte multitáctil completo.
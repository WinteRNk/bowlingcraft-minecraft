# BowlingCraft 0.1.9

Boliche de diez frames para una a cuatro personas por pista. Hay varias pistas, tiros de bonificación y cuatro colores de bola.

## Instalar y jugar

1. Usa Paper 26.2 (build 135) con Java 25. No hacen falta mods del cliente.
2. Con el servidor detenido, coloca [BowlingCraft-Paper-26.2-0.1.9.jar](downloads/BowlingCraft-Paper-26.2-0.1.9.jar?raw=true) en `plugins/`. Si actualizas, reemplaza el JAR anterior sin borrar la carpeta de datos.
3. Como operador, busca un área plana de unos 7 × 25 bloques y usa `/bowling modelo`. Haz clic derecho en el panel azul para unirte. Agáchate una vez para cargar el tiro y otra para lanzarlo.

## Compilar

Con JDK 25 y Maven, ejecuta `mvn clean package`. Paper proporciona las dependencias de ejecución. El JAR se genera en `target/`.

## Verificación

57 comprobaciones automatizadas pasaron, incluida una partida de 300 puntos y la revancha en una simulación. Falta probar la 0.1.9 con jugadores conectados.

Proyecto independiente de Winter’s Lab.

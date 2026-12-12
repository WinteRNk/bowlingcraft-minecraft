# BowlingCraft 0.1.8

[Descargar JAR para Paper](downloads/BowlingCraft-Paper-26.2-0.1.8.jar?raw=true)

Boliche de diez frames para una a cuatro personas por pista. Hay varias pistas, tiros de bonificación y cuatro colores de bola.

## Instalar y jugar

1. Usa Paper 26.2 (build 135) con Java 25. No hacen falta mods del cliente.
2. Con el servidor detenido, coloca `BowlingCraft-Paper-26.2-0.1.8.jar` en `plugins/`. Si actualizas, reemplaza el JAR anterior sin borrar la carpeta de datos.
3. Como operador, busca un área plana de unos 7 × 25 bloques y usa `/bowling modelo`. Haz clic derecho en el panel azul para unirte. Agáchate una vez para cargar el tiro y otra para lanzarlo.

## Compilar

Con JDK 25 y Maven, ejecuta `mvn clean package`. Paper proporciona las dependencias de ejecución. El JAR se genera en `target/`.

## Verificación

52 comprobaciones automatizadas y una partida simulada de 300 puntos en Paper. Falta comprobar cómo se siente el lanzamiento con jugadores reales.

Proyecto independiente de Winter’s Lab.

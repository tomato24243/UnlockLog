# UnlockLog

App Android que cambia el fondo de la pantalla de inicio según **cómo se desbloquea el teléfono**: un fondo para PIN y otro para huella o rostro.

## Funciones

- Dos fondos independientes: **PIN** y **huella / rostro**.
- Admite imágenes, GIF, WebP animado y video (sin audio).
- Efectos para imágenes: blanco y negro, sepia, tinte, desenfoque, oscurecer y transiciones.
- Registro de eventos dentro de la app para depurar.

## Cómo funciona

Android no informa de forma directa qué método se usó (al menos en el equipo de prueba), así que la app lo **estima por el tiempo** entre encender la pantalla y desbloquear:

1. Al encender la pantalla se prepara el fondo de huella / rostro.
2. Si pasa el tiempo límite sin desbloquear, cambia al fondo de PIN.
3. Al desbloquear, el fondo correcto ya está puesto.

El fondo es un *live wallpaper* (`WallpaperService`) dibujado con OpenGL.

## Limitaciones

- La detección es aproximada: un PIN muy rápido o una huella lenta pueden clasificarse mal. Ajusta el tiempo límite a tu forma de desbloquear.
- Los videos de más de 150 MB no se aceptan.
- Las animaciones GIF / WebP requieren Android 9 o superior.

## Instalación

1. Clona el repositorio y ábrelo en Android Studio.
2. Espera a que termine la sincronización de Gradle.
3. Conecta el teléfono con la depuración USB activada y pulsa **Run**.
4. En la app, elige las dos fotos o videos y activa el fondo animado.

Probada en un Moto Edge 50 Fusion con Android 16.

## Tecnologías

Kotlin, `WallpaperService`, OpenGL ES y `MediaPlayer`.

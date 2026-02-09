# DJIUnityNative

Android **AAR** plugin Unity-hoz, amely egy **NDK/C++ natív render plugin** implementaciot tartalmaz. A plugin fo celja, hogy a dron videofeed megjelenitesehez hasznalt **SurfaceTexture + OES (external) texture** frissitese megbizhatoan, **Unity render thread-en** tortenjen.

A projektet **AAR-kent** buildeld, majd masold be a Unity projektedbe:

```
DJIUnity/Assets/Plugins/Android/
  DJIUnityNative.aar
```

---

## Helye a teljes rendszerben

- **DJIBridge (AAR)**: DJI SDK integracio Androidon, stream fogadas/menedzsment es (tipikusan) MediaCodec dekodolas egy **Surface** kimenetre.
- **DJIUnityNative (AAR)**: Unity render thread-en letrehozza az **OES texturat**, es frame-enkent meghivja a `SurfaceTexture.updateTexImage()`-t.
- **DJIUnity (Unity app)**: C# vezerles, shader/UI megjelenites, AR overlay.

---

## Miert kell natív (NDK) plugin?

Unity alatt a rendereles gyakran kulon szalon fut. Az olyan muveleteket, mint:

- OpenGL ES texturak letrehozasa/torlese,
- `GL_TEXTURE_EXTERNAL_OES` texturara kotott `SurfaceTexture` frissitese (`updateTexImage()`),

celravezetobb **render thread-en** vegrehajtani. A DJIUnityNative ezt a Unity altal tamogatott mintaval oldja meg: Unity oldalon `GL.IssuePluginEvent(...)`, natív oldalon pedig egy render-event callback fut le.

---

## Gyors attekinto adat-ut

```mermaid
flowchart TB
  N1["DJIUnityNative: event 1 - create OES texture"]
  A1["Android: SurfaceTexture+Surface created from texId"]
  B1["DJIBridge: MediaCodec output -> Surface"]
  N2["DJIUnityNative: event 2 - updateTexImage each frame"]
  U1["DJIUnity: render (shader samples OES texture)"]
  N1 --> A1 --> B1 --> N2 --> U1
```

---

## Projekt fajlok (lenyeg)

### `NativeLib.kt`
Minimal Kotlin loader, amely betolti a natív library-t:
- `System.loadLibrary("djiunity")`
- pelda natív metódus: `external fun stringFromJNI(): String`

### `djiunity.cpp`
A valodi funkcionalitas itt van:
- `JNI_OnLoad` eltarolja a `JavaVM*`-et (render thread-es JNI hivasokhoz).
- OES textura letrehozas/torles OpenGL ES-sel.
- `SurfaceTexture.updateTexImage()` meghivasa render thread-en.

A kod globalisan tarolja:
- `g_texId` (OES texture id)
- `g_surfaceTexture` (JNI GlobalRef)
- `g_updateTexImage` (method id)

---

## Publikus natív API (exportalt fuggvenyek)

A natív library neve: **`djiunity`**.

### Render event callback
- `DJI_GetRenderEventFunc()` -> visszaadja a render thread callbacket.
- `DJI_GetTextureId()` -> visszaadja a letrehozott OES texture ID-t.

### SurfaceTexture regisztracio
- `DJI_SetSurfaceTexture(void* stPtr)`
  - egy Java oldali `SurfaceTexture` objektum pointeret var (`jobject`), amelyet GlobalRef-kent eltarol,
  - kikeresi es cache-eli az `updateTexImage()` method ID-t.
- `DJI_ClearSurfaceTexture()`
  - torli a GlobalRef-et es nullazza a belso allapotot.

### Render event ID-k
A callback eventID alapjan dolgozik:

- **1**: OES textura letrehozas/ujraletrehozas (`glGenTextures`, target: `GL_TEXTURE_EXTERNAL_OES`)
- **2**: frame frissites (`SurfaceTexture.updateTexImage()`)
- **3**: textura torles (`glDeleteTextures`)

---

## Tipikus integracio (konceptualis lepesek)

### 1) OES textura letrehozasa Unity render thread-en
Unity C# oldalon lekred a callback pointert, majd meghivod event 1-et:

```csharp
using System;
using System.Runtime.InteropServices;
using UnityEngine;

public class DJIUnityNativeClient : MonoBehaviour
{
    private const string LIB = "djiunity";

    [DllImport(LIB)] private static extern IntPtr DJI_GetRenderEventFunc();
    [DllImport(LIB)] private static extern int DJI_GetTextureId();

    private IntPtr _renderFunc;

    public int OesTexId { get; private set; }

    void Start()
    {
#if UNITY_ANDROID && !UNITY_EDITOR
        _renderFunc = DJI_GetRenderEventFunc();

        // Render thread: OES texture create
        GL.IssuePluginEvent(_renderFunc, 1);

        // Praktikusan a kovetkezo frame-ben / coroutine-ban erdemes lekerdezni,
        // mert az event aszinkron fut a render thread-en.
        OesTexId = DJI_GetTextureId();
#endif
    }
}
```

### 2) Android oldalon SurfaceTexture + Surface letrehozasa a texId-bol
Miutan megvan az OES texId, Android oldalon:
- `SurfaceTexture(oesTexId)`
- `Surface(surfaceTexture)`

Ezt a **Surface**-t adod at a dekodernek (DJIBridge / MediaCodec output).

### 3) A SurfaceTexture regisztralasa a natív pluginben
A natív plugin (event 2) csak akkor tud frissiteni, ha ismeri a `SurfaceTexture` objektumot.
Ehhez egyszer meg kell hivni:

- `DJI_SetSurfaceTexture(stPtr)`

ahol `stPtr` a Java `SurfaceTexture` `jobject` pointere (JNI oldali atadas).

### 4) Frame-enkenti frissites
Unity frame loopban (vagy amikor biztosan uj kep van) hivod:

```csharp
GL.IssuePluginEvent(_renderFunc, 2); // updateTexImage
```

### 5) Leallitas / takaritas
- `GL.IssuePluginEvent(_renderFunc, 3);` (textura torles)
- `DJI_ClearSurfaceTexture();` (GlobalRef torles)

---

## Per-frame szekvencia (attekinto)

```mermaid
sequenceDiagram
  participant U as DJIUnity (C#)
  participant R as RenderThread
  participant N as DJIUnityNative (C++)
  participant ST as SurfaceTexture
  participant B as DJIBridge (MediaCodec)

  Note over U,N: Setup
  U->>R: IssuePluginEvent(1)
  R->>N: OnRenderEvent(1) create OES tex
  N-->>U: OES texId available

  Note over B,ST: Streaming
  B-->>ST: decoder outputs frames to Surface

  loop each frame
    U->>R: IssuePluginEvent(2)
    R->>N: OnRenderEvent(2)
    N->>ST: updateTexImage()
    R-->>U: render video + AR
  end
```

---

## Fontos megjegyzesek (stabilitas)

- A `DJI_SetSurfaceTexture` a threadet szukseg eseten attach-eli a JVM-hez (`AttachCurrentThread`), majd hivas utan detach-el.
- `updateTexImage()` kivetelt dobhat, ilyenkor a kod exception-t clear-el es logol.
- A plugin periodikusan (kb. 1 masodpercenkent) heartbeat logot ir az update gyakorisagrol.

---

## Build (AAR)

Altalanos release build:

```bash
./gradlew assembleRelease
```

A kimeneti AAR a modul `build/outputs/aar/` mappajaban jelenik meg.

---

## Licenc

Add hozza a kivant licencet a repo gyokerbe (`LICENSE`).

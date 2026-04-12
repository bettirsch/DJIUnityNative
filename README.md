# DJIUnityNative

Deprecated standalone native plugin repo.

The native `djiunity` render-thread code has been moved into:

- `DJIBridge/src/main/cpp/CMakeLists.txt`
- `DJIBridge/src/main/cpp/djiunity.cpp`

From now on the Unity project should consume only:

```text
DJIUnity/Assets/Plugins/Android/DJIUnityBridge.aar
```

and should no longer ship a separate `DJIUnityNative-release.aar`.

This repo is kept only for history/reference while the migration settles.

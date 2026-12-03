# sherpa-onnx's JNI reads Kotlin config objects by their original class and
# field names. R8 must not rename those fields in release APKs.
-keep class com.k2fsa.sherpa.onnx.** { *; }

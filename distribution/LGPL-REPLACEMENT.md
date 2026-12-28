# Replacing the LGPL libraries

cueMIGRATE loads ConvertWithMoss and the libraries in `app/lib` from the module path. The jars are not sealed and are not renamed.

To use another build of one of those libraries, replace the jar in `app/lib` and start cueMIGRATE again. The bundled runtime is a normal JDK layout under `runtime/`. Its `legal/` directory belongs to that runtime and stays with it.

No cueMIGRATE patch is applied to ConvertWithMoss, uitools, java-vorbis-support, or flannel.

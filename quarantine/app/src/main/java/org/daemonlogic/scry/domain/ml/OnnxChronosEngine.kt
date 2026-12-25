package org.daemonlogic.scry.domain.ml

import org.daemonlogic.scry.domain.ml.onnx.OnnxChronosEngine as Impl

/** Alias for [org.daemonlogic.scry.domain.ml.onnx.OnnxChronosEngine]. */
class OnnxChronosEngine(
    modelFile: java.io.File? = null,
) : Impl(modelFile) {
    constructor(modelPath: String?) : this(modelPath?.let { java.io.File(it) })
}

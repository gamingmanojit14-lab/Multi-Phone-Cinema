package com.example.renderer

import com.example.domain.models.CropRegion

/**
 * Maps top-down video UV coordinates (v=0 at TOP, v=1 at BOTTOM) into OpenGL ES
 * texture coordinates (v=1 at TOP, v=0 at BOTTOM) with rotation metadata support.
 *
 * Quad vertex order (triangle strip):
 *   0: bottom-left  (-1, -1)
 *   1: bottom-right ( 1, -1)
 *   2: top-left     (-1,  1)
 *   3: top-right    ( 1,  1)
 */
object TextureCoordinateMapper {

    /**
     * Returns 8 floats representing (u, v) for [BL, BR, TL, TR] in OpenGL texture space
     * BEFORE SurfaceTexture.getTransformMatrix() is applied.
     */
    fun buildQuadTexCoords(
        region: CropRegion,
        rotationDegrees: Int = 0
    ): FloatArray {
        // Convert top-down video V [0=TOP..1=BOTTOM] into OpenGL bottom-up V [1=TOP..0=BOTTOM]
        val uLeft = region.startU
        val uRight = region.endU
        val vTop = 1f - region.startV
        val vBottom = 1f - region.endV

        val bl = rotatePoint(uLeft, vBottom, rotationDegrees)
        val br = rotatePoint(uRight, vBottom, rotationDegrees)
        val tl = rotatePoint(uLeft, vTop, rotationDegrees)
        val tr = rotatePoint(uRight, vTop, rotationDegrees)

        return floatArrayOf(
            bl.first, bl.second,
            br.first, br.second,
            tl.first, tl.second,
            tr.first, tr.second
        )
    }

    /**
     * Rotates a UV coordinate around the normalized texture center (0.5, 0.5).
     */
    fun rotatePoint(u: Float, v: Float, rotationDegrees: Int): Pair<Float, Float> {
        val normRot = ((rotationDegrees % 360) + 360) % 360
        val du = u - 0.5f
        val dv = v - 0.5f
        val (ru, rv) = when (normRot) {
            90 -> dv to -du
            180 -> -du to -dv
            270 -> -dv to du
            else -> du to dv
        }
        return (ru + 0.5f) to (rv + 0.5f)
    }

    fun applyTransformMatrix(matrix4x4: FloatArray, u: Float, v: Float): Pair<Float, Float> {
        val outU = matrix4x4[0] * u + matrix4x4[4] * v + matrix4x4[12]
        val outV = matrix4x4[1] * u + matrix4x4[5] * v + matrix4x4[13]
        return outU to outV
    }
}

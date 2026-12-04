package com.narostudios.launcher.launcher.customization

/** Validation for skin/cape PNG dimensions per Mojang's published formats. Pure: takes decoded sizes. */
object SkinValidator {
    enum class Kind { SKIN_64x64, SKIN_64x32_LEGACY, CAPE_64x32, CAPE_22x17, INVALID }

    fun classifySkin(w: Int, h: Int): Kind = when {
        w == 64 && h == 64 -> Kind.SKIN_64x64
        w == 64 && h == 32 -> Kind.SKIN_64x32_LEGACY
        else -> Kind.INVALID
    }

    fun classifyCape(w: Int, h: Int): Kind = when {
        w == 64 && h == 32 -> Kind.CAPE_64x32
        w == 22 && h == 17 -> Kind.CAPE_22x17
        // Higher-resolution capes are integer multiples of the base layouts.
        w % 64 == 0 && h % 32 == 0 && w / 64 == h / 32 -> Kind.CAPE_64x32
        else -> Kind.INVALID
    }

    /** Mojang's upload endpoint only accepts 64x64 skins; legacy 64x32 must be converted first. */
    fun uploadable(kind: Kind) = kind == Kind.SKIN_64x64

    /**
     * Heuristic for the slim (Alex) model: slim skins leave the 4th column of the arm texture transparent.
     * [alphaAt] reads the alpha of a pixel in a 64x64 skin.
     */
    fun looksSlim(alphaAt: (x: Int, y: Int) -> Int): Boolean {
        // Right arm front face is x 44..47 (classic) / 44..46 (slim), y 20..31; column x=47 is empty on slim skins.
        for (y in 20..31) if (alphaAt(47, y) != 0) return false
        return true
    }
}

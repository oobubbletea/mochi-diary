package com.localdiary.android

internal val baseFaces=listOf(AvatarFace.SLEEPY,AvatarFace.SMILING,AvatarFace.CURIOUS,AvatarFace.CALM,
    AvatarFace.WINK,AvatarFace.SHY,AvatarFace.PUFF,AvatarFace.GRIN,
    AvatarFace.FOCUSED,AvatarFace.DAZED,AvatarFace.SMUG,AvatarFace.UNIMPRESSED)

internal enum class FacePack(vararg val faces:AvatarFace) {
    OFFBEAT(AvatarFace.HUSH,AvatarFace.OVERLOAD,AvatarFace.SWAG,AvatarFace.BUFFER),
    DOPEY(AvatarFace.WHAT,AvatarFace.FIXATED,AvatarFace.IGNORE,AvatarFace.FLOATING),
    IDLE(AvatarFace.FISHBOWL,AvatarFace.DIZZY,AvatarFace.BUBBLE,AvatarFace.LOW_POWER),
    GOOF(AvatarFace.BUTTERFLY_NOSE,AvatarFace.BREAD_DREAM,AvatarFace.CLOUD_PUFF,AvatarFace.STAR_CATCH),
    CRAVINGS(AvatarFace.DRUMSTICK,AvatarFace.BOBA,AvatarFace.MELON,AvatarFace.SUNNY_EGG),
    WANDER(AvatarFace.KITTEN,AvatarFace.SAILING,AvatarFace.SAUCER,AvatarFace.NESTED_DREAM),
    DRAMA(AvatarFace.PEEK,AvatarFace.PROP,AvatarFace.CACKLE,AvatarFace.PANIC),
    LAUGH(AvatarFace.HOWL,AvatarFace.TEETH,AvatarFace.SNORT,AvatarFace.WHEEZE),
    CRY(AvatarFace.SOB,AvatarFace.POOL,AvatarFace.DRIP,AvatarFace.WAVES),
    GLITCH(AvatarFace.FUMING,AvatarFace.SHOCK,AvatarFace.VOID,AvatarFace.SIDE)
}

// Keep existing portraits drawable without offering the retired expressions in the picker.
internal val retiredComicFaces = setOf(AvatarFace.SNEAK, AvatarFace.STIFLE, AvatarFace.WHO_ME, AvatarFace.RASPBERRY)
internal val comicFaces = listOf(FacePack.OFFBEAT, FacePack.DOPEY, FacePack.IDLE, FacePack.GOOF,
    FacePack.CRAVINGS, FacePack.WANDER, FacePack.DRAMA)
    .flatMapTo(retiredComicFaces.toMutableSet()) { it.faces.asList() }

internal val extraFaces = FacePack.entries.flatMap { it.faces.asList() }

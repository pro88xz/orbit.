package com.devbangs.orbit

import kotlin.random.Random

/** Names people can say out loud, for before they pick their own. The server uses the same words for new accounts. */
internal object OrbitNames {
    val first = listOf(
        "amber", "aqua", "bold", "breezy", "bright", "calm", "cobalt", "coral", "cosmic", "crisp",
        "dusky", "early", "easy", "ember", "gentle", "golden", "happy", "hazel", "indigo", "ivory",
        "jolly", "kind", "lemon", "lucky", "lunar", "mellow", "merry", "mint", "misty", "neon", "noble",
        "ocean", "olive", "opal", "polar", "quick", "quiet", "rapid", "royal", "ruby", "sandy",
        "silver", "solar", "sunny", "swift", "velvet", "vivid", "warm", "wild", "windy"
    )
    val last = listOf(
        "badger", "bay", "breeze", "brook", "canyon", "cedar", "cloud", "comet", "cove", "crane",
        "delta", "dune", "echo", "falcon", "fern", "finch", "forest", "fox", "gale", "harbor", "hawk",
        "heron", "island", "koala", "lagoon", "lark", "lotus", "lynx", "maple", "meadow", "meteor",
        "moon", "nova", "otter", "panda", "pebble", "pine", "planet", "puffin", "raven", "reef",
        "river", "robin", "sky", "sparrow", "star", "stone", "summit", "tiger", "wave", "willow", "wren"
    )

    fun random(random: Random = Random): String = first.random(random) + last.random(random)

    /** The old automatic names, such as "orbit_2caaf39fc1" and "creator4821". */
    fun isMachineMade(name: String): Boolean = name.matches(Regex("^(orbit_[0-9a-f]{10,16}|creator[0-9]{4})$"))
}

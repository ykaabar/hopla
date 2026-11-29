package com.hopla.tv

/*
 * "Dans la même saga": Dune leads to Dune 2, Harry Potter to the other Harry Potter films. Two titles belong
 * together when they start with the same significant word, and with the same second one too when both have
 * one ("Harry Potter…" and "Harry Potter…", but not "Le Grand Voyage" and "Le Grand Bleu").
 */

// Articles and joining words never make a saga ("Le…" alone would match half the catalogue).
private val SMALL = setOf(
    "le", "la", "les", "l", "un", "une", "des", "de", "du", "d", "et", "a", "au", "aux", "en",
    "the", "an", "of", "and", "to", "in",
)

// Sequel markers are left out of the comparison: "Dune 2", "Dune Part Two" and "Rocky II" are still Dune and Rocky.
private val SEQUEL = setOf("part", "partie", "chapitre", "chapter", "volume", "vol", "episode", "ii", "iii", "iv", "v", "vi")

/** The significant words of a title, before any subtitle (": …" or " - …"), folded and without numbers. */
fun sagaWords(title: String): List<String> {
    val head = title.split(':', '–', '—').first().split(" - ").first()
    return searchKey(head).split(' ', '\'', '’', '.', ',', '!', '?', '&', '(', ')')
        .filter { w -> w.isNotEmpty() && w !in SMALL && w !in SEQUEL && !w.all(Char::isDigit) }
}

fun sameSaga(a: List<String>, b: List<String>): Boolean {
    if (a.isEmpty() || b.isEmpty() || a[0] != b[0] || a[0].length < 3) return false
    return a.size == 1 || b.size == 1 || a[1] == b[1]
}

/**
 * The other films of [movie]'s saga in [all], oldest first. The first pass only asks whether the raw name
 * contains the key word, which is cheap enough for 161 000 films; titles are cleaned only for what passes.
 */
fun sagaOf(movie: Movie, all: List<Movie>, limit: Int = 20): List<Movie> {
    val title = movie.title
    val words = sagaWords(title)
    val key = words.firstOrNull()?.takeIf { it.length >= 3 } ?: return emptyList()
    val own = searchKey(title)
    val seen = HashSet<String>().apply { add(own) }
    return all.asSequence()
        .filter { it.id != movie.id && searchKey(it.name).contains(key) }
        .filter { sameSaga(words, sagaWords(it.title)) }
        // The same film in another language or quality is not another episode of the saga.
        .filter { seen.add(searchKey(it.title)) }
        .take(200)
        .sortedWith(compareBy<Movie>({ if (it.year > 0) it.year else Int.MAX_VALUE }, { it.title }))
        .take(limit)
        .toList()
}

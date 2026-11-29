package com.hopla.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SagaTest {
    private fun m(id: Int, name: String, year: Int = 0) = Movie("$id", name, "Films", "", "u$id", 0, "", year)

    @Test fun sequelsAreFound() {
        val all = listOf(
            m(1, "FR - Dune (2021)", 2021), m(2, "FR - Dune : Deuxième partie (2024)", 2024), m(3, "FR - Dunkerque (2017)", 2017),
            m(4, "EN - Dune (2021)", 2021), m(5, "FR - Le Grand Voyage", 2004),
        )
        assertEquals(listOf("2"), sagaOf(all[0], all).map { it.id })
    }

    @Test fun twoWordSagasNeedBothWords() {
        assertTrue(sameSaga(sagaWords("Harry Potter à l'école des sorciers"), sagaWords("Harry Potter et la Chambre des secrets")))
        assertFalse(sameSaga(sagaWords("Le Grand Voyage"), sagaWords("Le Grand Bleu")))
        assertTrue(sameSaga(sagaWords("Rocky"), sagaWords("Rocky II")))
        assertTrue(sameSaga(sagaWords("Le Parrain"), sagaWords("Le Parrain 2")))
    }

    @Test fun articlesAloneMatchNothing() {
        assertTrue(sagaWords("Le 7").isEmpty())
        assertFalse(sameSaga(sagaWords("Le 7"), sagaWords("Le 8")))
    }

    @Test fun oldestFirst() {
        val all = listOf(m(1, "Rocky Balboa", 2006), m(2, "Rocky", 1976), m(3, "Rocky II", 1979))
        assertEquals(listOf("2", "3"), sagaOf(all[0], all).map { it.id })
    }
}

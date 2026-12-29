package app.simy.study
import org.junit.Assert.*
import org.junit.Test

class StudyTest {
    @Test fun duplicateTasksAreIndependent() {
        val rows=readRows("""[{"text":"Math"},{"text":"Math"},null]""")
        assertEquals(2,rows.size)
        assertNotEquals(rows.first().getString("rowId"),rows.last().getString("rowId"))
        assertTrue(readRows("invalid").isEmpty())
    }
    @Test fun summaryRespectsBudget() {
        val notes="Study notes improve recall. ".repeat(20)
        assertEquals("Study notes improve recall. Study notes improve recall.",summarizeNotes(notes,10))
    }
}

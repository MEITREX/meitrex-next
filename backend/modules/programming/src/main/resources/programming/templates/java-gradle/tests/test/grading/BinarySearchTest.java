package grading;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import exercise.BinarySearch;
import org.junit.jupiter.api.Test;

// Every test class needs these two annotations. Without them, nothing stops the student's code from changing the results.
@Policy(value = "policy.yaml", withinPath = "classes/java/main/exercise")
@Public
class BinarySearchTest {

    private static final int[] NUMBERS = {1, 3, 5, 7, 9, 11};

    @Test
    void findsValues() {
        for (int i = 0; i < NUMBERS.length; i++) {
            assertEquals(i, BinarySearch.indexOf(NUMBERS, NUMBERS[i]));
        }
    }

    @Test
    void reportsMissingValues() {
        assertEquals(-1, BinarySearch.indexOf(NUMBERS, 4));
        assertEquals(-1, BinarySearch.indexOf(NUMBERS, 12));
    }

    @Test
    void acceptsEmptyArray() {
        assertEquals(-1, BinarySearch.indexOf(new int[0], 1));
    }
}

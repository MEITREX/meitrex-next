package hidden;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import exercise.BinarySearch;
import org.junit.jupiter.api.Test;

// If the exercise has a due date, the tests in this directory run only after it. So the code of students cannot read them.
// The other tests must not use anything from here.
@Policy(value = "policy.yaml", withinPath = "classes/java/main/exercise")
@Public
class BinarySearchHiddenTest {

    @Test
    void findsValuesInLargeArrays() {
        int[] numbers = new int[100_000];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = 2 * i;
        }
        assertEquals(77_777, BinarySearch.indexOf(numbers, 155_554));
        assertEquals(-1, BinarySearch.indexOf(numbers, 155_555));
    }
}

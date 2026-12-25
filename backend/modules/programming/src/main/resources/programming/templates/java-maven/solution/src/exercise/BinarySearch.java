package exercise;

public class BinarySearch {

    /**
     * Looks for a value in an array that is sorted in ascending order.
     *
     * @return the index of the value, or -1 if the array does not contain it
     */
    public static int indexOf(int[] sorted, int value) {
        int low = 0;
        int high = sorted.length - 1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (sorted[middle] < value) {
                low = middle + 1;
            } else if (sorted[middle] > value) {
                high = middle - 1;
            } else {
                return middle;
            }
        }
        return -1;
    }
}

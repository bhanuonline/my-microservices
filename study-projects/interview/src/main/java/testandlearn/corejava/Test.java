package testandlearn.corejava;

import java.util.Arrays;

public class Test {

    public static void main(String[] args) {
        int[] arr = {4, 6, 7, 89, 32, -1, 65};
        sortDescending(arr);
        System.out.println(Arrays.toString(arr)); // [89, 65, 32, 7, 6, 4, -1]
    }

    /**
     * Selection sort, descending order, in place.
     * Each pass finds the largest remaining element and swaps it into position
     * once, so it does at most n-1 swaps (the original swapped on every comparison).
     * Time O(n^2), space O(1).
     */
    static void sortDescending(int[] arr) {
        if (arr == null || arr.length < 2) {
            return;
        }
        for (int i = 0; i < arr.length - 1; i++) {
            int maxIdx = i;
            for (int j = i + 1; j < arr.length; j++) {
                if (arr[j] > arr[maxIdx]) {
                    maxIdx = j;
                }
            }
            System.out.println(maxIdx+" "+i);
            if (maxIdx != i) {
                swap(arr, i, maxIdx);
            }
        }
    }

    private static void swap(int[] arr, int i, int j) {
        int temp = arr[i];
        arr[i] = arr[j];
        arr[j] = temp;
    }
}

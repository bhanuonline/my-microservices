# Sorting Algorithms

Practice code: `study-projects/interview/src/main/java/testandlearn/corejava/Test.java`

---

## Quick rule to identify a sort

| What you see in the code | Algorithm |
|---|---|
| Compares **neighbours** `arr[j]` vs `arr[j+1]` | **Bubble sort** |
| Finds `minIdx` / `maxIdx` in inner loop, then **one swap** per pass | **Selection sort** |
| Compares `arr[i]` vs `arr[j]` and **swaps every time** | **Exchange sort** (naive selection) |
| Shifts elements right and inserts `key` into place | **Insertion sort** |

---

## 1. Exchange sort (naive version, what I first wrote)

```java
for (int i = 0; i < arr.length - 1; i++) {
    for (int j = i + 1; j < arr.length; j++) {
        if (arr[j] > arr[i]) {        // descending
            int temp = arr[j];
            arr[j] = arr[i];
            arr[i] = temp;
        }
    }
}
```

- Works, but swaps **every time** a bigger element is found.
- Many swaps are wasted: a value is moved to `i`, then pushed out again by a bigger one.

---

## 2. Selection sort (improved with `maxIdx`)

```java
static void sortDescending(int[] arr) {
    if (arr == null || arr.length < 2) return;
    for (int i = 0; i < arr.length - 1; i++) {
        int maxIdx = i;                          // assume current is largest
        for (int j = i + 1; j < arr.length; j++) {
            if (arr[j] > arr[maxIdx]) {
                maxIdx = j;                      // only remember the index
            }
        }
        if (maxIdx != i) {                       // skip self-swap
            swap(arr, i, maxIdx);                // ONE swap per pass
        }
    }
}
```

### What is `maxIdx` for?

- It **remembers the position** of the largest element in the unsorted part (`i..end`).
- The inner loop only **searches**; it does not swap.
- After the search, a **single swap** puts the max at position `i`.
- `if (maxIdx != i)` avoids swapping an element with itself when it is already in place.

### Dry run: first pass, `i = 0`, array `{4, 6, 7, 89, 32, -1, 65}`

| j | arr[j] | vs arr[maxIdx] | maxIdx |
|---|---|---|---|
| start | | | 0 (4) |
| 1 | 6 | 6 > 4 ✔ | 1 |
| 2 | 7 | 7 > 6 ✔ | 2 |
| 3 | 89 | 89 > 7 ✔ | 3 |
| 4 | 32 | ✘ | 3 |
| 5 | -1 | ✘ | 3 |
| 6 | 65 | ✘ | 3 |

`swap(0, 3)` → `{89, 6, 7, 4, 32, -1, 65}` (1 swap; exchange sort did 3 swaps here)

Debug output of `maxIdx i` for every pass:

```
3 0
6 1
4 2
4 3
6 4
6 5
```

### Exchange vs selection: same comparisons, fewer swaps

For `{4, 6, 7, 89, 32, -1, 65}` (n = 7):

| | Comparisons | Swaps |
|---|---|---|
| Exchange sort | 21 | **14** |
| Selection sort | 21 | **6** |

- Comparisons are always `n(n-1)/2` for both.
- Selection sort makes **at most n-1 swaps**, the fewest of the basic sorts.
- A swap costs 3 assignments, so fewer swaps matter when moving data is expensive (large objects, writes to flash or disk).
- Time complexity is still **O(n²)** because of the comparisons.

---

## 3. Bubble sort

```java
static void bubbleSortDescending(int[] arr) {
    for (int i = 0; i < arr.length - 1; i++) {
        boolean swapped = false;
        for (int j = 0; j < arr.length - 1 - i; j++) {
            if (arr[j] < arr[j + 1]) {        // compare neighbours
                swap(arr, j, j + 1);
                swapped = true;
            }
        }
        if (!swapped) break;                  // already sorted: stop early
    }
}
```

- Each pass "bubbles" the smallest (for descending) to the **end**.
- `arr.length - 1 - i`: the last `i` elements are already in place.
- `swapped` flag means the best case (already sorted) is **O(n)**.

---

## 4. Insertion sort

```java
static void insertionSortAscending(int[] arr) {
    for (int i = 1; i < arr.length; i++) {
        int key = arr[i];
        int j = i - 1;
        while (j >= 0 && arr[j] > key) {
            arr[j + 1] = arr[j];              // shift right
            j--;
        }
        arr[j + 1] = key;                     // insert
    }
}
```

- Like sorting playing cards in your hand.
- Very fast on **nearly sorted** data: O(n) best case.
- Java's `Arrays.sort` (TimSort, for objects) uses insertion sort for small runs.

---

## 5. Merge sort (divide and conquer)

**Idea:** split the array in half, sort each half recursively, then **merge** the two sorted halves.

```java
static void mergeSort(int[] arr, int left, int right) {
    if (left >= right) return;                    // 0 or 1 element: already sorted
    int mid = left + (right - left) / 2;          // avoids int overflow of (left+right)/2
    mergeSort(arr, left, mid);
    mergeSort(arr, mid + 1, right);
    merge(arr, left, mid, right);
}

static void merge(int[] arr, int left, int mid, int right) {
    int[] temp = new int[right - left + 1];       // extra O(n) space
    int i = left, j = mid + 1, k = 0;
    while (i <= mid && j <= right) {
        if (arr[i] <= arr[j]) temp[k++] = arr[i++];   // <= keeps it STABLE
        else                  temp[k++] = arr[j++];
    }
    while (i <= mid)   temp[k++] = arr[i++];      // leftovers from left half
    while (j <= right) temp[k++] = arr[j++];      // leftovers from right half
    System.arraycopy(temp, 0, arr, left, temp.length);
}

// call: mergeSort(arr, 0, arr.length - 1);
```

### Dry run: `{4, 6, 7, 89, 32, -1, 65}`

```
Split:  [4 6 7 89]            [32 -1 65]
        [4 6] [7 89]          [32 -1] [65]
        [4][6] [7][89]        [32][-1] [65]

Merge:  [4 6] [7 89]          [-1 32] [65]
        [4 6 7 89]            [-1 32 65]
        [-1 4 6 7 32 65 89]
```

### Key points
- **Always O(n log n)**: log n levels of splitting, and each level does O(n) merge work.
- **Stable**, because of `arr[i] <= arr[j]` (on a tie the left element wins).
- Needs **O(n) extra space** for the temp array, which is its main drawback.
- Very good for **linked lists**: merging only re-links nodes, so no extra array and no random access are needed.
- Used for **external sorting** (data too big for RAM: sort chunks on disk, then merge).

---

## 6. Quick sort (divide and conquer)

**Idea:** pick a **pivot**, then **partition** so that smaller elements go to its left and larger ones to its right. The pivot is now in its final place. Recurse on both sides.

```java
static void quickSort(int[] arr, int low, int high) {
    if (low >= high) return;
    int p = partition(arr, low, high);            // pivot now at its final index p
    quickSort(arr, low, p - 1);
    quickSort(arr, p + 1, high);
}

// Lomuto partition: last element is the pivot
static int partition(int[] arr, int low, int high) {
    int pivot = arr[high];
    int i = low - 1;                              // end of the "smaller than pivot" zone
    for (int j = low; j < high; j++) {
        if (arr[j] < pivot) {
            i++;
            swap(arr, i, j);
        }
    }
    swap(arr, i + 1, high);                       // put pivot right after the smaller zone
    return i + 1;
}

// call: quickSort(arr, 0, arr.length - 1);
```

### Dry run: first partition of `{4, 6, 7, 89, 32, -1, 65}`, pivot = 65

```
j=0  4  < 65 → i=0, swap(0,0)  [4 6 7 89 32 -1 65]
j=1  6  < 65 → i=1, swap(1,1)  [4 6 7 89 32 -1 65]
j=2  7  < 65 → i=2, swap(2,2)  [4 6 7 89 32 -1 65]
j=3  89 ✘
j=4  32 < 65 → i=3, swap(3,4)  [4 6 7 32 89 -1 65]
j=5  -1 < 65 → i=4, swap(4,5)  [4 6 7 32 -1 89 65]
end: swap(5,6)                 [4 6 7 32 -1 65 89]
                                              ^ 65 is in its final place (index 5)
```

Then recurse on `[4 6 7 32 -1]` and `[89]`.

### Key points
- **Average O(n log n)**, and usually the **fastest in practice**: it works in place and is cache friendly.
- **Worst case O(n²)**: when the pivot is always the smallest or largest element, e.g. an **already sorted** array with a last-element pivot.
  - Fixes: a **random pivot**, **median-of-three**, or switching to heap sort when recursion gets too deep (**IntroSort**, used by C++ `std::sort`).
- **In place**: only O(log n) recursion stack on average (O(n) in the worst case).
- **Not stable**: long-distance swaps can reorder equal elements.
- Many duplicates? Use **3-way partitioning** (`< pivot | == pivot | > pivot`), as Dual-Pivot Quicksort in Java does.

---

## 7. Heap sort

**Idea:** build a **max-heap** (a binary tree stored in the array, where every parent is ≥ its children). The largest element is then at index 0. Swap it to the end, shrink the heap by one, fix the heap, and repeat.

**Array as a tree:** for the node at index `i`
- left child = `2*i + 1`
- right child = `2*i + 2`
- parent = `(i - 1) / 2`

```java
static void heapSort(int[] arr) {
    int n = arr.length;
    // 1. Build max-heap: heapify every non-leaf node, from the bottom up
    for (int i = n / 2 - 1; i >= 0; i--) {
        heapify(arr, n, i);
    }
    // 2. Repeatedly move the max (root) to the end and shrink the heap
    for (int end = n - 1; end > 0; end--) {
        swap(arr, 0, end);          // largest goes to its final place
        heapify(arr, end, 0);       // restore the heap on the remaining 'end' elements
    }
}

// "Sift down": push arr[i] down until it is >= both children
static void heapify(int[] arr, int heapSize, int i) {
    while (true) {
        int largest = i;
        int left = 2 * i + 1, right = 2 * i + 2;
        if (left < heapSize && arr[left] > arr[largest])   largest = left;
        if (right < heapSize && arr[right] > arr[largest]) largest = right;
        if (largest == i) return;   // heap property holds
        swap(arr, i, largest);
        i = largest;                // continue down
    }
}
```

### Dry run: `{4, 6, 7, 89, 32, -1, 65}`

Build max-heap (heapify i = 2, 1, 0):

```
Start               After build
      4                   89
    /   \               /    \
   6     7            32      65
  / \   / \          /  \    /  \
 89 32 -1 65        6    4  -1   7

array: [89, 32, 65, 6, 4, -1, 7]
```

Extract phase (swap root to end, re-heapify):

```
swap 89 → end   [65, 32, 7, 6, 4, -1 | 89]
swap 65 → end   [32, 6, 7, -1, 4 | 65, 89]
swap 32 → end   [7, 6, 4, -1 | 32, 65, 89]
...
result          [-1, 4, 6, 7, 32, 65, 89]
```

### Key points
- **Always O(n log n)** (best, average and worst).
- **O(1) extra space**: in place, no recursion needed.
- Building the heap is **O(n)**, not O(n log n), because most nodes are near the bottom and sift down only a little.
- **Not stable**.
- Slower than quick sort in practice: it jumps around the array (`i` → `2i+1`), which is cache unfriendly.
- Used as the **fallback in IntroSort**: when quick sort recurses too deep, switch to heap sort to avoid O(n²).
- The same heap idea powers **`PriorityQueue`** in Java. Use it for **top-K problems** ("K largest elements") in O(n log k) without sorting everything.

---

## 8. Counting sort (non-comparison sort)

**Idea:** don't compare elements at all. **Count** how many times each value occurs, then write the values back in order. This only works for **integers in a small, known range**.

### Simple version (plain ints)

```java
static void countingSort(int[] arr) {
    if (arr.length == 0) return;
    int min = Arrays.stream(arr).min().getAsInt();
    int max = Arrays.stream(arr).max().getAsInt();
    int[] count = new int[max - min + 1];          // k = range size

    for (int x : arr) count[x - min]++;            // offset by min handles negatives

    int idx = 0;
    for (int v = 0; v < count.length; v++) {
        while (count[v]-- > 0) arr[idx++] = v + min;
    }
}
```

### Stable version (needed when sorting records by a key, and for radix sort)

```java
static int[] countingSortStable(int[] arr, int min, int max) {
    int[] count = new int[max - min + 1];
    for (int x : arr) count[x - min]++;

    // prefix sums: count[v] = number of elements <= v → their end position
    for (int v = 1; v < count.length; v++) count[v] += count[v - 1];

    int[] out = new int[arr.length];
    for (int i = arr.length - 1; i >= 0; i--) {    // go BACKWARDS to stay stable
        out[--count[arr[i] - min]] = arr[i];
    }
    return out;
}
```

### Dry run: `{4, 2, 2, 8, 3, 3, 1}` (min = 1, max = 8)

```
value:  1 2 3 4 5 6 7 8
count:  1 2 2 1 0 0 0 1
output: 1 2 2 3 3 4 8
```

### Key points
- **O(n + k)** time and **O(k)** extra space, where `k = max - min + 1`.
- It **beats the O(n log n) limit** because it never compares elements. That limit only applies to comparison sorts.
- **Great when k is small** compared to n: exam marks (0–100), ages (0–120), ratings (1–5), or characters (`count[26]` for 'a'–'z').
- **Terrible when the range is huge**: sorting `{1, 1_000_000_000}` would need an array of a billion counters.
- Only for **integers or keys that map to integers**, not general objects or doubles.
- The stable version is the building block of **radix sort** (sort digit by digit using counting sort).
- Interview pattern: `int[] freq = new int[26]` for anagram and character-frequency problems is counting sort thinking.

---

## Merge sort vs quick sort

| | Merge sort | Quick sort |
|---|---|---|
| Approach | Split in the middle, the work happens in **merge** | Pick a pivot, the work happens in **partition** |
| Best / average | O(n log n) | O(n log n) |
| Worst | **O(n log n)**, guaranteed | **O(n²)** with bad pivots |
| Extra space | **O(n)** | O(log n) stack, in place |
| Stable | **Yes** | No |
| Speed in practice | Slower on arrays (copying, extra memory) | **Usually fastest** on arrays (cache friendly) |
| Linked lists | **Excellent** | Poor (needs random access) |
| External / huge data | **Yes** (merge sorted chunks from disk) | No |
| Parallelism | Easy (halves are independent) | Also possible |
| Java uses it for | `Arrays.sort(Object[])`, `Collections.sort` (TimSort = merge + insertion) | `Arrays.sort(int[])` and other primitives (Dual-Pivot Quicksort) |

**One-liner for interviews:**
> "Quick sort is usually faster in practice because it sorts in place and is cache friendly, but it can degrade to O(n²) and isn't stable. Merge sort guarantees O(n log n) and is stable, but needs O(n) extra space."

### Why Java picks different sorts for primitives and objects
- **Primitives (`int[]`)**: stability is meaningless (two equal `5`s are indistinguishable), so Java picks the fastest option: Dual-Pivot Quicksort.
- **Objects (`Employee[]`)**: stability matters. If you sort by name and then by department, people in the same department stay in name order. So Java uses TimSort, which is stable.

---

## Selection vs bubble side by side

| | Selection sort | Bubble sort |
|---|---|---|
| Compares | `arr[maxIdx]` vs `arr[j]` (can be far apart) | Adjacent `arr[j]` vs `arr[j+1]` |
| Each pass | Puts the max/min at the **front** (`i`) | Pushes the max/min to the **end** |
| Swaps per pass | At most 1 | Many |
| Early exit | No | Yes, with the `swapped` flag |
| Stable? | No | Yes |

---

## Complexity cheat sheet

| Algorithm | Best | Average | Worst | Space | Stable |
|---|---|---|---|---|---|
| Bubble | O(n) | O(n²) | O(n²) | O(1) | Yes |
| Selection | O(n²) | O(n²) | O(n²) | O(1) | No |
| Insertion | O(n) | O(n²) | O(n²) | O(1) | Yes |
| Merge | O(n log n) | O(n log n) | O(n log n) | O(n) | Yes |
| Quick | O(n log n) | O(n log n) | O(n²) | O(log n) | No |
| Heap | O(n log n) | O(n log n) | O(n log n) | O(1) | No |
| Counting | O(n + k) | O(n + k) | O(n + k) | O(k) | Yes (prefix-sum version) |

`k` = range of values (`max - min + 1`).

**Stable** means equal elements keep their original relative order.

---

## When to use which

| Situation | Use | Why |
|---|---|---|
| General-purpose sorting of an array in RAM | **Quick sort** (or just `Arrays.sort`) | Fastest on average, in place |
| Need a **guaranteed** O(n log n) (real-time or latency-critical) | **Merge sort** or **heap sort** | No O(n²) worst case |
| Need a **stable** sort (multi-key sorting of objects) | **Merge sort / TimSort** | Equal elements keep their order |
| Sorting a **linked list** | **Merge sort** | No random access needed, O(1) extra space with re-linking |
| Data **too big for memory** (files on disk) | **External merge sort** | Sort chunks, then k-way merge |
| **Memory is very limited** and you need O(n log n) | **Heap sort** | In place, O(1) extra space, guaranteed O(n log n) |
| **Small** arrays (about 10–50 elements) | **Insertion sort** | Low overhead; that's why TimSort and quicksort use it for small parts |
| **Nearly sorted** data | **Insertion sort** / TimSort | Close to O(n) |
| **Writes/swaps are expensive** (flash memory) | **Selection sort** | At most n-1 swaps |
| Teaching, or checking whether data is already sorted | **Bubble sort** (with the `swapped` flag) | Simple; O(n) on sorted input |
| Integers in a small known range (ages, marks 0–100) | **Counting sort** | O(n + k), no comparisons |
| Only need the **top K** elements, not a full sort | **Heap** (`PriorityQueue` of size K) | O(n log k) instead of O(n log n) |
| Integers with many digits but bounded length (phone numbers, IDs) | **Radix sort** (repeated stable counting sort) | O(d · (n + k)) |

### Heap sort vs counting sort in one line each
- **Heap sort**: guaranteed O(n log n) with O(1) memory, for any comparable data, but slower than quick sort in practice.
- **Counting sort**: O(n + k) and faster than any comparison sort, but only for integers in a small range.

**Rule of thumb:** in real code, use `Arrays.sort` / `Collections.sort` / `list.sort`. Write your own sort only in interviews, or for special cases such as linked lists, external data, or a custom constraint.

---

## In real Java code

```java
Arrays.sort(intArr);                                   // primitives: Dual-Pivot Quicksort
Arrays.sort(integerArr, Collections.reverseOrder());   // objects: TimSort, descending
list.sort(Comparator.reverseOrder());
```

- Primitives use **Dual-Pivot Quicksort** (not stable, which doesn't matter for primitives).
- Objects use **TimSort** (stable, a hybrid of merge sort and insertion sort).
- For descending `int[]`: sort ascending, then reverse, or box to `Integer[]`.

---

# Interview Questions & Answers

**Contents**
- **Concepts:** Q1–Q12
- **Coding:** Q13–Q19
- **Tricky follow-ups:** Q20–Q22

Shared helpers used by the code below:

```java
static void swap(int[] arr, int i, int j) {
    int temp = arr[i]; arr[i] = arr[j]; arr[j] = temp;
}

static class ListNode {
    int val; ListNode next;
    ListNode(int val) { this.val = val; }
}
```

---

## Part A: Concept questions

### Q1. Why can't a comparison-based sort be faster than O(n log n)?

**Answer: the decision-tree argument.**
- A comparison sort only learns about the data by asking "is a < b?". Each question has **2 outcomes**.
- Draw every possible run of the algorithm as a binary tree. Each internal node is one comparison and each leaf is one final ordering.
- The input could be any of the **n!** permutations, and each needs a different leaf, so the tree needs **at least n! leaves**.
- A binary tree with n! leaves has height **≥ log₂(n!)**.
- By Stirling's approximation, **log₂(n!) ≈ n log₂ n − 1.44n = Θ(n log n)**.
- So in the worst case **every** comparison sort needs Ω(n log n) comparisons. Merge sort and heap sort are optimal.

**Example:** your array has n = 7, so 7! = 5040 orderings and log₂(5040) ≈ 12.3. Any comparison sort needs **at least 13 comparisons** in the worst case.

**Follow-up: "So how is counting sort O(n)?"**
It **doesn't compare** elements. It uses the values directly as array indexes, so the lower bound doesn't apply. The price is that it only works for integers in a small range.

---

### Q2. What is a stable sort and when does it matter?

**Answer:** a sort is **stable** if elements that compare as equal keep their **original relative order**.

```
Input  (sorted by name):  [Amit-IT, Bina-HR, Chen-IT, Dev-HR]
Sort by dept, STABLE:     [Bina-HR, Dev-HR, Amit-IT, Chen-IT]   ← names still A→Z inside each dept
Sort by dept, UNSTABLE:   [Dev-HR, Bina-HR, Chen-IT, Amit-IT]   ← possible, name order lost
```

**When it matters:**
- **Multi-key sorting in steps:** sort by the secondary key first, then stable-sort by the primary key. (Spreadsheets and table UIs do this when you click column headers.)
- **Sorting objects/records** where other fields matter.
- **Radix sort** only works if each digit pass is stable.

**When it doesn't matter:** primitives. Two `5`s are indistinguishable.

| Stable | Unstable |
|---|---|
| Bubble, Insertion, Merge, Counting, TimSort | Selection, Quick, Heap |

**Why selection sort is unstable:** `{5a, 5b, 2}`: the min is 2, so swap it with index 0 to get `{2, 5b, 5a}`. The long-distance swap jumped 5a over 5b.

---

### Q3. Merge sort and quick sort are both O(n log n). Why is quick sort usually faster?

**Answer: Big-O hides constants and memory behaviour.**

1. **Cache locality:** partition scans the array sequentially in place, so the CPU cache and prefetcher work well. Merge sort keeps reading from 2 places and writing to a 3rd (the temp array).
2. **No extra memory:** merge sort allocates and copies into a temp array at every level, which is about n log n extra writes. Quick sort swaps in place.
3. **Tight inner loop:** partition is just a compare, an increment and an occasional swap.

**But merge sort does fewer comparisons:**
- Quick sort: about **1.39 n log₂ n** comparisons on average.
- Merge sort: about **n log₂ n** in the worst case.

So when **comparisons are expensive** (objects compared through `compareTo`, string comparisons), merge sort can win. This is one more reason Java uses a merge-based sort (TimSort) for objects.

**Interview line:**
> "Same asymptotic complexity, but quick sort has better constants: it's in place and cache friendly. Merge sort makes fewer comparisons, which matters when comparing is expensive, and it's stable."

---

### Q4. When does quick sort become O(n²), and how do you prevent it?

**Answer:** when the pivot is always the **smallest or largest** element. Each partition then splits n into **0 and n-1**, giving n + (n-1) + ... + 1 = **O(n²)**.

**Inputs that trigger it (with a first or last element pivot):**
- An already **sorted** array.
- A **reverse-sorted** array.
- **All elements equal** (with Lomuto partition, nothing is `< pivot`, so every split is 0 / n-1).

**Fixes:**

| Fix | How | Result |
|---|---|---|
| **Random pivot** | Swap a random element into the pivot position | Expected O(n log n) for **every** input |
| **Median-of-three** | Pivot = median of the first, middle and last elements | Fixes sorted and reverse-sorted input |
| **3-way partition** | Split into `< p`, `== p`, `> p` and don't recurse on the `==` part | Fixes many duplicates |
| **IntroSort** | If recursion depth > 2·log n, switch to heap sort | Worst case guaranteed O(n log n) |
| **Insertion sort for small parts** | Below about 16–47 elements | Faster in practice |

```java
// Random pivot: add at the start of partition()
int r = low + ThreadLocalRandom.current().nextInt(high - low + 1);
swap(arr, r, high);              // now arr[high] is a random pivot
```

**Deep point:** a fixed pivot rule can be attacked. An attacker can craft input that forces O(n²) (an "anti-quicksort" attack). That's a denial-of-service risk on servers that sort user input. A random pivot or IntroSort removes it.

---

### Q5. Why is building a heap O(n) and not O(n log n)?

**Answer:** `heapify` (sift down) costs as much as the node's **height** (the distance to the bottom), not its depth. Most nodes are near the bottom.

| Level from bottom | Number of nodes | Max sift-down work |
|---|---|---|
| Leaves (h = 0) | n/2 | 0 |
| h = 1 | n/4 | 1 |
| h = 2 | n/8 | 2 |
| h | n / 2^(h+1) | h |

Total = Σ (n / 2^(h+1)) · h = (n/2) · Σ h/2^h = (n/2) · 2 = **O(n)**

**Contrast:** building by **inserting one by one** (sift up) costs as much as each node's **depth**. Most nodes are deep (about log n), so that way is **O(n log n)**.

**Bottom line:** bottom-up heapify (`for i = n/2-1 down to 0`) is O(n). The extract phase is still n × log n, so heap sort overall is O(n log n).

---

### Q6. Which sorts are in place? Which are adaptive?

- **In place:** uses O(1) extra memory, or O(log n) for the recursion stack.
- **Adaptive:** runs faster when the input is already partly sorted.

| Sort | In place? | Adaptive? |
|---|---|---|
| Bubble (with flag) | ✅ | ✅ O(n) on sorted input |
| Selection | ✅ | ❌ always O(n²) |
| Insertion | ✅ | ✅ O(n + number of inversions) |
| Merge | ❌ O(n) | ❌ (standard version) |
| Quick | ✅ O(log n) stack | ❌ (can get *worse* on sorted input) |
| Heap | ✅ O(1) | ❌ |
| Counting | ❌ O(k) | ❌ |
| TimSort | ❌ O(n) | ✅ O(n) on sorted input |

**Deep point:** insertion sort's cost is **O(n + I)**, where I is the number of inversions (out-of-order pairs). On nearly sorted data I is small, so it's nearly linear. That's why TimSort uses it.

---

### Q7. Why does Java use different algorithms for `int[]` and `Object[]`?

| | `Arrays.sort(int[])` and other primitives | `Arrays.sort(Object[])`, `Collections.sort`, `List.sort` |
|---|---|---|
| Algorithm | **Dual-Pivot Quicksort** (Yaroslavskiy, Java 7+) | **TimSort** (Java 7+; plain merge sort before that) |
| Stable? | No (not needed) | **Yes, guaranteed by the Javadoc** |
| Why | Equal primitives are indistinguishable, so pick the fastest | Objects have other fields, so stability is required |
| Comparison cost | Cheap (`<` on ints) | Expensive (`compareTo` / `Comparator` calls), so fewer comparisons helps |

**Dual-Pivot Quicksort in short:**
- Picks **two pivots** p1 ≤ p2 and splits into 3 parts: `< p1`, `p1..p2`, `> p2`.
- This means fewer passes over memory than single-pivot quick sort.
- Uses **insertion sort** for tiny arrays.
- Uses **counting sort** for large `byte[]`, `short[]` and `char[]` arrays (their range is small).
- Newer JDKs (14+) fall back to **heap sort** if recursion gets too deep, so the worst case is O(n log n).

**Also good to know:**
- `Arrays.parallelSort` (Java 8+) splits large arrays across the ForkJoin pool, sorts the pieces in parallel and merges them. Small arrays are sorted sequentially.

---

### Q8. What is TimSort and why is it good for real data?

**Answer:** TimSort is a **hybrid of merge sort and insertion sort**, written by Tim Peters for Python (2002). Java uses it for objects.

Real-world data is rarely random. It often contains already sorted pieces (for example, appended logs or mostly sorted lists). TimSort takes advantage of that.

**How it works:**
1. **Find runs:** scan for naturally ascending sequences, or strictly descending ones, which get reversed in place.
2. **minrun:** if a run is shorter than *minrun* (usually 32–64), extend it with **binary insertion sort**. Insertion sort is fast on small inputs.
3. **Merge runs** using a stack. Rules on the run lengths keep merges **balanced** (similar sizes), like merge sort.
4. **Galloping mode:** if one run keeps "winning" during a merge (7 times in a row), switch to an exponential/binary search to copy whole blocks at once.

| Case | Cost |
|---|---|
| Already sorted / reverse sorted | **O(n)**: one run, nothing to merge |
| Worst case | **O(n log n)** |
| Space | O(n) worst case (temp array up to n/2) |
| Stable | ✅ |

---

### Q9. How does `Collections.sort()` work internally?

**Since Java 8:**

```
Collections.sort(list)  →  list.sort(null)
```

**Default `List.sort` (used by `LinkedList` and others):**
1. `Object[] a = list.toArray();` copies the elements to an array.
2. `Arrays.sort(a, comparator);` sorts with TimSort.
3. A `ListIterator` writes each element back.

That's why sorting a `LinkedList` with `Collections.sort` is still O(n log n): it doesn't sort the nodes directly, it copies them to an array.

**`ArrayList` overrides `sort`:**
- It sorts its internal array **directly** (no copy).
- Simplified version of the JDK 8 code:

```java
public void sort(Comparator<? super E> c) {
    final int expectedModCount = modCount;
    Arrays.sort((E[]) elementData, 0, size, c);
    if (modCount != expectedModCount) throw new ConcurrentModificationException();
    modCount++;
}
```

**Can it throw `ConcurrentModificationException`? Yes:**
- If the list is modified **during** the sort (for example, by a comparator with side effects), the modCount check at the end fails.
- Sorting **increments modCount**. So if you sort while iterating over the list, the iterator's next `next()` call throws CME.

```java
for (String s : list) {
    Collections.sort(list);   // CME on the next loop step
}
```

---

### Q10. How do you sort 10 GB of data with only 1 GB of RAM?

**Answer: external merge sort.**

**Phase 1: create sorted runs**
1. Read about 800 MB at a time (leave room for JVM overhead).
2. Sort the chunk in memory (`Arrays.sort` / quick sort).
3. Write it to disk as a sorted **run file**.

This gives about 13 sorted files.

**Phase 2: k-way merge**
1. Open all k run files, each with a small read buffer.
2. Put the **first element of each file** into a **min-heap** of size k.
3. Repeat: poll the min → write it to the output buffer → push the next element from the same file.
4. When the heap is empty, the output file is fully sorted.

```
run1.txt ─┐
run2.txt ─┼─→ [min-heap of size k] ─→ output.txt (sorted)
  ...     │
runK.txt ─┘
```

**Complexity:**
- CPU: O(N log N) overall. Each merge step is O(log k).
- I/O: each byte is read and written about twice (once per phase). On disk, **I/O dominates**, so the goal is to minimise the number of passes.
- Too many runs to buffer them all at once? Do a **multi-pass merge** (merge 10 at a time, then merge those results).

**Where it's used in practice:** the Unix `sort` command, database `ORDER BY` when the data spills to disk, and the MapReduce/Spark shuffle sort.

**Why merge sort:** it reads and writes **sequentially**, which suits disks. Quick sort needs random access.

---

### Q11. Can recursion depth be a problem in quick sort?

**Answer: yes.** In the worst case quick sort recurses **n levels deep**. A sorted array of 100,000 elements with a last-element pivot gives a `StackOverflowError`.

**Fix:** recurse only on the **smaller** part and **loop** on the bigger part. The stack depth is then at most **O(log n)**, guaranteed, because each recursive call gets at most half the elements.

```java
static void quickSortSafe(int[] arr, int low, int high) {
    while (low < high) {
        int p = partition(arr, low, high);
        if (p - low < high - p) {             // left part is smaller
            quickSortSafe(arr, low, p - 1);   // recurse on the small side
            low = p + 1;                      // loop on the big side
        } else {
            quickSortSafe(arr, p + 1, high);
            high = p - 1;
        }
    }
}
```

**Note:** this fixes the **stack** only. The **time** can still be O(n²) with bad pivots, so combine it with a random pivot.

**Other sorts:**
- **Merge sort:** depth is always log n.
- **Heap sort:** iterative, so no recursion at all.

---

### Q12. What is the Comparable/Comparator contract, and what breaks if you violate it?

**The contract for `compare(a, b)`:**
1. **Antisymmetric:** `sgn(compare(a,b)) == -sgn(compare(b,a))`.
2. **Transitive:** if `a > b` and `b > c`, then `a > c`.
3. **Consistent equality:** if `compare(a,b) == 0`, then `a` and `b` compare the same way to every `c`.
4. **Recommended:** be consistent with `equals`, so `compare(a,b) == 0` exactly when `a.equals(b)`.

**Classic bugs:**

```java
// ❌ BUG 1: subtraction overflows
(a, b) -> a - b
// compare(Integer.MIN_VALUE, 1) = MIN_VALUE - 1 = MAX_VALUE (positive!)
// → it says MIN_VALUE > 1

// ✅ FIX
(a, b) -> Integer.compare(a, b)          // or Comparator.naturalOrder()

// ❌ BUG 2: casting a double difference to int
(a, b) -> (int) (a.price - b.price)      // 0.5 - 0.2 = 0.3 → (int) 0 → "equal"!
// ✅ FIX
Comparator.comparingDouble(Item::price)

// ❌ BUG 3: null fields → NullPointerException
Comparator.comparing(Employee::name)
// ✅ FIX
Comparator.comparing(Employee::name, Comparator.nullsLast(Comparator.naturalOrder()))
```

**What breaks:**

| Violation | Symptom |
|---|---|
| Not transitive / inconsistent (random, or buggy logic) | TimSort throws **`IllegalArgumentException: Comparison method violates its general contract!`** (it notices the contradiction during a merge) |
| Overflow in the subtraction | Silently **wrong order** |
| `compare == 0` but `!equals` | **`TreeSet` / `TreeMap` treat the objects as duplicates**, so `add()` returns false and the element is lost |

```java
// TreeSet uses compare(), not equals()
Set<Employee> set = new TreeSet<>(Comparator.comparing(Employee::name));
set.add(new Employee("Ravi", "IT"));
set.add(new Employee("Ravi", "HR"));   // returns false: second Ravi is DROPPED
```

---

## Part B: Coding questions

### Q13. Sort an array of 0s, 1s and 2s in one pass (Dutch National Flag)

**Approach:** 3 pointers, the same idea as quick sort's 3-way partition.

```
[0 0 0 | 1 1 1 | ? ? ? ? | 2 2 2]
        ^low    ^mid    ^high
 0..low-1  = 0s
 low..mid-1 = 1s
 mid..high  = unknown (still to check)
 high+1..   = 2s
```

```java
static void sortColors(int[] arr) {
    int low = 0, mid = 0, high = arr.length - 1;
    while (mid <= high) {
        if (arr[mid] == 0) {
            swap(arr, low++, mid++);
        } else if (arr[mid] == 1) {
            mid++;
        } else {                         // arr[mid] == 2
            swap(arr, mid, high--);      // DON'T move mid: the swapped-in value is unchecked
        }
    }
}
```

**Complexity:** O(n) time, O(1) space, a single pass.

**Common follow-ups:**
- **Why `mid++` after swapping a 0?**
  - The value coming from `low` was already checked: it's a 1, or `low == mid`.
- **Why not `mid++` after swapping a 2?**
  - The value coming from `high` hasn't been checked yet. It could be a 0, 1 or 2.
- **Simpler alternative?**
  - Counting sort: count the 0s, 1s and 2s, then write them back.
  - Also O(n), but it takes 2 passes.

---

### Q14. Find the Kth largest element

**Three approaches:**

| Approach | Time | Space | Notes |
|---|---|---|---|
| Sort, then `arr[n-k]` | O(n log n) | O(1)–O(n) | Simplest |
| **Min-heap of size k** | O(n log k) | O(k) | Good for **streams**, and doesn't modify the input |
| **QuickSelect** | **O(n) avg**, O(n²) worst | O(1) | Fastest on average, but **modifies** the array |

```java
// Approach 1: min-heap of size k. The heap keeps the k largest seen so far.
static int kthLargestHeap(int[] nums, int k) {
    PriorityQueue<Integer> minHeap = new PriorityQueue<>();
    for (int x : nums) {
        minHeap.offer(x);
        if (minHeap.size() > k) minHeap.poll();   // drop the smallest
    }
    return minHeap.peek();                        // smallest of the k largest = kth largest
}

// Approach 2: QuickSelect. Partition, then continue on ONE side only.
static int kthLargestQuickSelect(int[] nums, int k) {
    int target = nums.length - k;                 // its index in ascending order
    int low = 0, high = nums.length - 1;
    while (true) {
        int r = low + ThreadLocalRandom.current().nextInt(high - low + 1);
        swap(nums, r, high);                      // random pivot
        int p = partition(nums, low, high);       // Lomuto partition from section 6
        if (p == target) return nums[p];
        if (p < target) low = p + 1;
        else            high = p - 1;
    }
}
```

**Why QuickSelect is O(n) on average:** it continues on only **one** side, so the work is n + n/2 + n/4 + ... ≈ **2n**. Quick sort recurses on **both** sides, which gives n log n.

**Follow-up: "Can you get O(n) in the worst case?"**
Yes, with **median of medians** for choosing the pivot. It has big constants, so it's rarely used in practice.

**Follow-up: "Top K elements, not just the Kth?"**
Use the same min-heap. At the end the heap contains the top K.

---

### Q15. Merge two sorted arrays / merge K sorted lists

**(a) Merge `nums2` into `nums1` in place.** `nums1` has length m + n, and only its first m elements are valid.

```java
static void mergeInPlace(int[] nums1, int m, int[] nums2, int n) {
    int i = m - 1, j = n - 1, k = m + n - 1;    // fill from the END
    while (j >= 0) {
        if (i >= 0 && nums1[i] > nums2[j]) nums1[k--] = nums1[i--];
        else                               nums1[k--] = nums2[j--];
    }
}
```

- **Why fill from the end?**
  - The free space is at the end of `nums1`.
  - Filling from the front would overwrite `nums1` values that haven't been processed yet.
- **Why loop only while `j >= 0`?**
  - Once `nums2` is used up, the remaining `nums1` elements are already in the right place.
- **Complexity:** O(m + n) time, O(1) space.

**(b) Merge K sorted linked lists:** a min-heap of the current heads.

```java
static ListNode mergeKLists(ListNode[] lists) {
    PriorityQueue<ListNode> pq = new PriorityQueue<>(Comparator.comparingInt((ListNode node) -> node.val));
    for (ListNode head : lists) if (head != null) pq.offer(head);

    ListNode dummy = new ListNode(0), tail = dummy;
    while (!pq.isEmpty()) {
        ListNode smallest = pq.poll();
        tail.next = smallest;
        tail = smallest;
        if (smallest.next != null) pq.offer(smallest.next);   // next from the same list
    }
    return dummy.next;
}
```

| Approach | Time (N = total nodes) |
|---|---|
| Merge lists one by one | O(N · k) ❌ |
| **Min-heap** | **O(N log k)** |
| Divide and conquer (merge pairs, like merge sort) | O(N log k), no heap needed |

This is the same idea as Phase 2 of external sorting (Q10).

---

### Q16. Sort a linked list in O(n log n)

**Answer: merge sort.** Merging only re-links nodes, and merge sort doesn't need random access.

```java
static ListNode sortList(ListNode head) {
    if (head == null || head.next == null) return head;

    // 1. Find the middle: slow ends at the LAST node of the first half
    ListNode slow = head, fast = head.next;
    while (fast != null && fast.next != null) {
        slow = slow.next;
        fast = fast.next.next;
    }
    ListNode second = slow.next;
    slow.next = null;                                // 2. cut the list in two

    return mergeLists(sortList(head), sortList(second));   // 3. sort halves, merge
}

static ListNode mergeLists(ListNode a, ListNode b) {
    ListNode dummy = new ListNode(0), tail = dummy;
    while (a != null && b != null) {
        if (a.val <= b.val) { tail.next = a; a = a.next; }   // <= keeps it stable
        else                { tail.next = b; b = b.next; }
        tail = tail.next;
    }
    tail.next = (a != null) ? a : b;                 // attach the leftover
    return dummy.next;
}
```

**Common follow-ups:**
- **Why `fast = head.next` and not `fast = head`?**
  - With 2 nodes and `fast = head`, `slow` moves to node 2.
  - The split becomes 2 + 0 instead of 1 + 1.
  - The same 2-node list is then sorted again and again, which is **infinite recursion** (a StackOverflowError).
- **Why not quick sort?**
  - Partitioning needs random access or two pointers moving toward each other, which a singly linked list can't do.
  - Picking a good pivot is also hard.
- **Complexity:**
  - O(n log n) time, O(log n) recursion stack.
  - Bottom-up (iterative) merge sort gets the space down to O(1).

---

### Q17. Count the inversions in an array

**Inversion:** a pair (i, j) with i < j and `arr[i] > arr[j]`. It measures how far the array is from sorted.

**Brute force:** check every pair, O(n²).

**Merge sort trick, O(n log n):** during a merge, if `arr[j]` (right half) is smaller than `arr[i]` (left half), then `arr[j]` is also smaller than **every remaining element of the left half** (`arr[i..mid]`), because that half is sorted. So add `mid - i + 1` in one step.

```java
static long countInversions(int[] arr, int left, int right) {
    if (left >= right) return 0;
    int mid = left + (right - left) / 2;
    long count = countInversions(arr, left, mid) + countInversions(arr, mid + 1, right);

    int[] temp = new int[right - left + 1];
    int i = left, j = mid + 1, k = 0;
    while (i <= mid && j <= right) {
        if (arr[i] <= arr[j]) {
            temp[k++] = arr[i++];
        } else {
            count += mid - i + 1;            // arr[i..mid] are all > arr[j]
            temp[k++] = arr[j++];
        }
    }
    while (i <= mid)   temp[k++] = arr[i++];
    while (j <= right) temp[k++] = arr[j++];
    System.arraycopy(temp, 0, arr, left, temp.length);
    return count;
}
```

**Your array `{4, 6, 7, 89, 32, -1, 65}` has 7 inversions:**
- `(4,-1)`, `(6,-1)`, `(7,-1)`, `(32,-1)`
- `(89,32)`, `(89,-1)`, `(89,65)`

**Deep points:**
- Use a **`long`** for the count. The maximum is n(n-1)/2, which overflows `int` for n > about 65,000.
- **Inversions = the number of swaps bubble sort makes**, and the number of shifts insertion sort makes. Each adjacent swap fixes exactly one inversion.
- Real-world use: comparing two rankings, for example how similar two users' movie rankings are (Kendall tau distance).

---

### Q18. Sort characters by frequency / group anagrams

**(a) Sort characters by frequency** (`"tree"` → `"eert"` or `"eetr"`). This is **bucket sort**: the index is the frequency.

```java
@SuppressWarnings("unchecked")
static String frequencySort(String s) {
    Map<Character, Integer> freq = new HashMap<>();
    for (char c : s.toCharArray()) freq.merge(c, 1, Integer::sum);

    List<Character>[] buckets = new List[s.length() + 1];     // bucket[f] = chars appearing f times
    for (Map.Entry<Character, Integer> e : freq.entrySet()) {
        int f = e.getValue();
        if (buckets[f] == null) buckets[f] = new ArrayList<>();
        buckets[f].add(e.getKey());
    }

    StringBuilder sb = new StringBuilder();
    for (int f = buckets.length - 1; f > 0; f--) {            // highest frequency first
        if (buckets[f] == null) continue;
        for (char c : buckets[f]) sb.append(String.valueOf(c).repeat(f));
    }
    return sb.toString();
}
```

- **Complexity:** O(n). A frequency can never be more than n, so n + 1 buckets are enough.
- **Alternative:** a max-heap of (char, freq) pairs, O(n + u log u) where u = the number of unique chars.

**(b) Group anagrams** (`["eat","tea","tan","ate","nat","bat"]` → `[[eat,tea,ate],[tan,nat],[bat]]`, groups can come out in any order because they come from a HashMap):

```java
static List<List<String>> groupAnagrams(String[] words) {
    Map<String, List<String>> groups = new HashMap<>();
    for (String w : words) {
        int[] count = new int[26];                       // counting sort idea
        for (char c : w.toCharArray()) count[c - 'a']++;
        String key = Arrays.toString(count);             // same letters → same key
        groups.computeIfAbsent(key, k -> new ArrayList<>()).add(w);
    }
    return new ArrayList<>(groups.values());
}
```

| Key choice | Cost per word (L = length) |
|---|---|
| Sort the word's letters (`"eat"` → `"aet"`) | O(L log L) |
| **Letter-count key** | **O(L)** |

**Related problem: check whether two strings are anagrams:**
- Use one `int[26]`.
- `++` for each letter of the first string, `--` for each letter of the second.
- They're anagrams if every count is 0 at the end.
- O(n) time and O(1) space. No sorting needed.

---

### Q19. Sort objects by more than one field

**Task:** sort by dept ascending, then salary descending, then name ascending.

```java
record Employee(String name, String dept, double salary) {}

employees.sort(
    Comparator.comparing(Employee::dept)
              .thenComparing(Comparator.comparingDouble(Employee::salary).reversed())
              .thenComparing(Employee::name));

// Streams version
List<Employee> sorted = employees.stream()
        .sorted(Comparator.comparing(Employee::dept).thenComparing(Employee::name))
        .toList();
```

**Pitfalls interviewers check:**

```java
// ❌ .reversed() at the END reverses the WHOLE chain, not just the last key
Comparator.comparing(Employee::dept).thenComparing(Employee::salary).reversed();
//   → dept DESC and salary DESC

// ❌ Lambda type inference fails with .reversed()
Comparator.comparing(e -> e.name()).reversed();          // compile error: e is an Object
// ✅ Fixes
Comparator.comparing(Employee::name).reversed();         // method reference
Comparator.comparing((Employee e) -> e.name()).reversed();

// ✅ Avoid boxing for primitive keys
Comparator.comparingInt(...) / comparingLong(...) / comparingDouble(...)

// ✅ Handle nulls
Comparator.comparing(Employee::dept, Comparator.nullsLast(Comparator.naturalOrder()))
```

**The pre-Java 8 way** (still sometimes asked):

```java
Collections.sort(list, new Comparator<Employee>() {
    public int compare(Employee a, Employee b) {
        int c = a.dept().compareTo(b.dept());
        if (c != 0) return c;
        c = Double.compare(b.salary(), a.salary());      // b vs a → descending
        if (c != 0) return c;
        return a.name().compareTo(b.name());
    }
});
```

---

## Part C: Tricky follow-ups

### Q20. Which sort would you pick in each scenario?

| Scenario | Pick | Reason |
|---|---|---|
| Lots of **duplicate** values | **3-way quick sort**, or counting sort if the range is small | Equal elements are handled in one pass |
| **Nearly sorted** data | **Insertion sort** / TimSort | O(n + inversions) |
| **Very limited memory**, need guaranteed O(n log n) | **Heap sort** | O(1) extra space, no worst-case blow-up |
| Need **stability** | **Merge sort** / TimSort | |
| **Linked list** | **Merge sort** | No random access needed |
| **Huge data** on disk | **External merge sort** | Sequential I/O |
| **Tiny arrays** (< about 20 elements) | **Insertion sort** | Lowest overhead |
| **Expensive swaps/writes** | **Selection sort** | ≤ n-1 swaps |
| **Expensive comparisons** | **Merge sort** / TimSort | Fewer comparisons than quick sort |
| **Multi-core**, huge array | `Arrays.parallelSort` / parallel merge sort | The two halves are independent |
| Integers, **small range** | **Counting sort** | O(n + k) |
| Sorting **untrusted user input** on a server | **Random-pivot quick sort / IntroSort / TimSort** | Avoids the anti-quicksort DoS (Q4) |

---

### Q21. Can you make selection sort stable? Can you make quick sort stable?

**Selection sort:**
- **How:** don't swap. Remove the min and **shift** the elements between it and position i one step right, then put the min at i (like insertion sort).
- **Result:** stable.
- **Cost:** you lose its only advantage. It now does O(n²) moves instead of ≤ n-1 swaps.

**Quick sort:**
- **How:** partition into **separate** `less`, `equal` and `greater` lists, keeping the order of elements within each list.
- **Result:** stable.
- **Cost:** O(n) extra memory, so it's no longer in place, and that's the main reason to use quick sort.

**Universal trick (works for any sort):**
- Attach each element's **original index**, and compare by `(value, index)`.
- No two elements are equal any more, so the result is effectively stable.
- **Cost:** O(n) extra space.

**Interview line:**
> "Yes, but you give up the property that made the algorithm worth choosing. If I need stability, I'd just use merge sort or TimSort."

---

### Q22. "Which sorting algorithm is the best?"

**Answer:** there's no single best one. Ask clarifying questions first. That's what the interviewer is looking for.

1. **How much data?** Does it fit in memory?
2. **What type?** Primitives or objects? Integers in a small range?
3. **Does stability matter?**
4. **Memory limits?**
5. **Is the data already partly sorted?** Many duplicates?
6. **Average case or guaranteed worst case?**

**Then give a default:**
> "In production I'd use the library sort: `Arrays.sort` / `List.sort`. It's well tested, adaptive (TimSort) and optimized. I'd write a custom sort only for special cases: linked lists, external data, small-range integers, or a top-K problem where a heap avoids a full sort."

---

See also: `docs/learning/interview/sort-answers.md` (Comparable vs Comparator).

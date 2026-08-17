def quick_sort(arr):
    if len(arr) <= 1:
        return arr
    pivot = arr[len(arr) // 2]
    left = [x for x in arr if x < pivot]
    middle = [x for x in arr if x == pivot]
    right = [x for x in arr if x > pivot]
    return quick_sort(left) + middle + quick_sort(right)

if __name__ == "__main__":
    test_cases = [
        [3, 6, 8, 10, 1, 2, 1],
        [],
        [5],
        [9, 8, 7, 6, 5, 4, 3, 2, 1],
        [1, 2, 3, 4, 5]
    ]
    for i, arr in enumerate(test_cases):
        sorted_arr = quick_sort(arr)
        print(f"Test {i+1}: {'Passed' if sorted_arr == sorted(arr) else 'Failed'}")
        print(f"  Input: {arr}")
        print(f"  Output: {sorted_arr}")
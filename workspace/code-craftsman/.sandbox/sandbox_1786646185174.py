from typing import List, Any


def quicksort(arr: List[Any]) -> List[Any]:
    """
    快速排序（非原地，返回新列表）
    时间复杂度：平均 O(n log n)，最坏 O(n²)
    空间复杂度：O(log n) 平均递归栈深度
    """
    if len(arr) <= 1:
        return arr.copy() if arr else []

    pivot = arr[len(arr) // 2]
    left = [x for x in arr if x < pivot]
    middle = [x for x in arr if x == pivot]
    right = [x for x in arr if x > pivot]

    return quicksort(left) + middle + quicksort(right)


import unittest

class TestQuicksort(unittest.TestCase):
    def test_empty_list(self):
        self.assertEqual(quicksort([]), [])

    def test_single_element(self):
        self.assertEqual(quicksort([42]), [42])

    def test_sorted_list(self):
        self.assertEqual(quicksort([1, 2, 3, 4]), [1, 2, 3, 4])

    def test_reverse_sorted_list(self):
        self.assertEqual(quicksort([4, 3, 2, 1]), [1, 2, 3, 4])

    def test_with_duplicates(self):
        self.assertEqual(quicksort([3, 1, 4, 1, 5, 9, 2, 6, 5]), [1, 1, 2, 3, 4, 5, 5, 6, 9])

    def test_negative_numbers(self):
        self.assertEqual(quicksort([-3, -1, -4, 0, 2]), [-4, -3, -1, 0, 2])


if __name__ == "__main__":
    unittest.main()

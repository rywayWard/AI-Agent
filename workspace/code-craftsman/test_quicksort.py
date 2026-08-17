from typing import List, Any


def bubblesort(arr: List[Any]) -> List[Any]:
    """
    冒泡排序（非原地，返回新列表）
    时间复杂度：平均 O(n²)，最坏 O(n²)，最好 O(n)（已优化）
    空间复杂度：O(1) 额外空间（不计返回列表）
    """
    if len(arr) <= 1:
        return arr.copy() if arr else []

    # 创建副本避免修改原列表
    result = arr.copy()
    n = len(result)
    
    # 优化：若某轮无交换，则已有序
    for i in range(n):
        swapped = False
        # 每轮将最大元素“冒泡”到末尾，所以范围递减
        for j in range(0, n - i - 1):
            if result[j] > result[j + 1]:
                result[j], result[j + 1] = result[j + 1], result[j]
                swapped = True
        # 若未发生交换，提前退出
        if not swapped:
            break

    return result


import unittest


class TestBubblesort(unittest.TestCase):
    def test_empty_list(self):
        self.assertEqual(bubblesort([]), [])

    def test_single_element(self):
        self.assertEqual(bubblesort([42]), [42])

    def test_sorted_list(self):
        self.assertEqual(bubblesort([1, 2, 3, 4]), [1, 2, 3, 4])

    def test_reverse_sorted_list(self):
        self.assertEqual(bubblesort([4, 3, 2, 1]), [1, 2, 3, 4])

    def test_with_duplicates(self):
        self.assertEqual(bubblesort([3, 1, 4, 1, 5, 9, 2, 6, 5]), [1, 1, 2, 3, 4, 5, 5, 6, 9])

    def test_negative_numbers(self):
        self.assertEqual(bubblesort([-3, -1, -4, 0, 2]), [-4, -3, -1, 0, 2])


if __name__ == "__main__":
    unittest.main()

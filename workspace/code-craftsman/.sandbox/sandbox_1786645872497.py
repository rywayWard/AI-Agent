from typing import List
import random


def quicksort(arr: List[int]) -> List[int]:
    """
    快速排序实现（返回新列表，非原地）
    时间复杂度：平均 O(n log n)，最坏 O(n²)
    空间复杂度：O(log n) 平均递归栈深度
    """
    if len(arr) <= 1:
        return arr.copy()  # 返回副本，保持不可变语义
    
    pivot = arr[len(arr) // 2]  # 选择中间元素作为 pivot，减少最坏情况概率
    left = [x for x in arr if x < pivot]
    middle = [x for x in arr if x == pivot]
    right = [x for x in arr if x > pivot]
    
    return quicksort(left) + middle + quicksort(right)


def quicksort_inplace(arr: List[int], low: int = 0, high: int = None) -> None:
    """
    原地快速排序（Lomuto 分区方案）
    修改原列表，不返回新列表
    """
    if high is None:
        high = len(arr) - 1
    if low < high:
        pi = _partition(arr, low, high)
        quicksort_inplace(arr, low, pi - 1)
        quicksort_inplace(arr, pi + 1, high)


def _partition(arr: List[int], low: int, high: int) -> int:
    """Lomuto 分区：pivot 为 arr[high]"""
    pivot = arr[high]
    i = low - 1  # 小于 pivot 的元素的索引
    for j in range(low, high):
        if arr[j] <= pivot:
            i += 1
            arr[i], arr[j] = arr[j], arr[i]
    arr[i + 1], arr[high] = arr[high], arr[i + 1]
    return i + 1


# 示例用法与测试入口（仅用于验证）
if __name__ == "__main__":
    test_cases = [
        [],
        [1],
        [3, 1, 4, 1, 5, 9, 2, 6],
        [5, 5, 5, 5],
        [9, 8, 7, 6, 5, 4, 3, 2, 1]
    ]
    print("Quicksort (non-inplace):")
    for i, case in enumerate(test_cases):
        result = quicksort(case)
        print(f"Test {i+1}: {case} → {result}")
    
    print("\nQuicksort (in-place):")
    for i, case in enumerate(test_cases):
        arr_copy = case.copy()
        quicksort_inplace(arr_copy)
        print(f"Test {i+1}: {case} → {arr_copy}")

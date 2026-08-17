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


# 示例用法（仅用于演示，不作为测试）
if __name__ == "__main__":
    test_data = [3, 6, 8, 10, 1, 2, 1]
    print("Original:", test_data)
    print("Sorted:  ", quicksort(test_data))

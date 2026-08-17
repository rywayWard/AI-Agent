from typing import List


def bubble_sort(arr: List[int]) -> List[int]:
    """
    对整数列表进行冒泡排序（升序）。
    
    时间复杂度：O(n²) 最坏/平均，O(n) 最好（已排序时可优化）
    空间复杂度：O(1)
    
    Args:
        arr: 待排序的整数列表
    
    Returns:
        新的已排序列表（不修改原列表）
    """
    if len(arr) <= 1:
        return arr.copy()
    
    # 创建副本避免修改原列表
    result = arr.copy()
    n = len(result)
    
    # 外层循环控制轮数
    for i in range(n):
        # 标志位：检测本轮是否发生交换，用于提前终止
        swapped = False
        # 内层循环进行相邻比较与交换，每轮后最大元素“冒泡”到末尾
        # 优化：第 i 轮后，最后 i 个元素已就位，故 j < n - i - 1
        for j in range(0, n - i - 1):
            if result[j] > result[j + 1]:
                result[j], result[j + 1] = result[j + 1], result[j]
                swapped = True
        # 若本轮无交换，说明已有序，提前退出
        if not swapped:
            break
    
    return result


# 测试用例
if __name__ == "__main__":
    # 基本测试
    assert bubble_sort([]) == []
    assert bubble_sort([1]) == [1]
    assert bubble_sort([3, 1, 4, 1, 5, 9, 2, 6]) == [1, 1, 2, 3, 4, 5, 6, 9]
    assert bubble_sort([5, 4, 3, 2, 1]) == [1, 2, 3, 4, 5]
    assert bubble_sort([1, 2, 3, 4, 5]) == [1, 2, 3, 4, 5]  # 已排序
    
    print("OK - All tests passed!")
    print(f"Sorted result: {bubble_sort([3, 1, 4, 1, 5, 9, 2, 6])}")
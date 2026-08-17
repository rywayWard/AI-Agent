def bubble_sort(arr: list[int]) -> list[int]:
    """
    对整数列表执行冒泡排序（升序）。
    
    时间复杂度：O(n²) 最坏/平均，O(n) 最好（已排序时可优化）
    空间复杂度：O(1) 原地排序
    
    Args:
        arr: 待排序的整数列表
    
    Returns:
        排序后的新列表（不修改原列表）
    """
    if not arr:
        return []
    
    # 创建副本避免修改原数组
    result = arr.copy()
    n = len(result)
    
    # 外层循环控制轮数
    for i in range(n):
        # 标志位：若某轮未发生交换，说明已有序，提前退出
        swapped = False
        # 内层循环进行相邻比较和交换，每轮最大元素“冒泡”到末尾
        # 每轮后末尾 i 个元素已就位，故范围缩小
        for j in range(0, n - i - 1):
            if result[j] > result[j + 1]:
                result[j], result[j + 1] = result[j + 1], result[j]
                swapped = True
        # 若本轮无交换，数组已有序
        if not swapped:
            break
    
    return result


# 示例用法和简单测试
if __name__ == "__main__":
    test_cases = [
        [],
        [1],
        [3, 1, 4, 1, 5, 9, 2, 6],
        [5, 4, 3, 2, 1],
        [1, 2, 3, 4, 5]
    ]
    
    print("Bubble Sort Test Results:")
    for i, case in enumerate(test_cases):
        sorted_case = bubble_sort(case)
        print(f"Test {i+1}: {case} → {sorted_case}")
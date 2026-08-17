def quicksort(arr):
    """
    快速排序实现
    
    Args:
        arr: 待排序的列表
        
    Returns:
        排序后的新列表
    """
    # 基本情况：空列表或单个元素
    if len(arr) <= 1:
        return arr.copy() if arr else []
    
    # 选择基准元素（这里选择中间元素以避免最坏情况）
    pivot = arr[len(arr) // 2]
    
    # 分割数组
    left = [x for x in arr if x < pivot]
    middle = [x for x in arr if x == pivot]
    right = [x for x in arr if x > pivot]
    
    # 递归排序并合并
    return quicksort(left) + middle + quicksort(right)


def quicksort_inplace(arr, low=0, high=None):
    """
    原地快速排序实现（更节省内存）
    
    Args:
        arr: 待排序的列表（会修改原列表）
        low: 排序范围的起始索引
        high: 排序范围的结束索引
    """
    if high is None:
        high = len(arr) - 1
    
    if low < high:
        # 获取分区点
        pivot_index = partition(arr, low, high)
        
        # 递归排序左右两部分
        quicksort_inplace(arr, low, pivot_index - 1)
        quicksort_inplace(arr, pivot_index + 1, high)


def partition(arr, low, high):
    """
    分区函数：将数组分为小于和大于基准的两部分
    """
    # 选择最后一个元素作为基准
    pivot = arr[high]
    
    # 较小元素的索引
    i = low - 1
    
    for j in range(low, high):
        # 如果当前元素小于或等于基准
        if arr[j] <= pivot:
            i += 1
            arr[i], arr[j] = arr[j], arr[i]
    
    # 将基准元素放到正确位置
    arr[i + 1], arr[high] = arr[high], arr[i + 1]
    return i + 1


# 测试代码
if __name__ == "__main__":
    # 测试用例
    test_cases = [
        [],
        [1],
        [3, 1, 4, 1, 5, 9, 2, 6, 5, 3, 5],
        [5, 4, 3, 2, 1],
        [1, 2, 3, 4, 5],
        [-3, -1, -4, 0, 2, 1],
        [10, 5, 8, 3, 7, 1, 9, 4, 6, 2]
    ]
    
    print("=== 快速排序测试 ===")
    for i, test_arr in enumerate(test_cases):
        original = test_arr.copy()
        sorted_arr = quicksort(test_arr)
        print(f"测试 {i+1}: {original} -> {sorted_arr}")
    
    print("\n=== 原地快速排序测试 ===")
    for i, test_arr in enumerate(test_cases):
        original = test_arr.copy()
        arr_copy = test_arr.copy()
        quicksort_inplace(arr_copy)
        print(f"测试 {i+1}: {original} -> {arr_copy}")

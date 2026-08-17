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
        return arr
    
    # 选择基准元素（这里选择中间元素）
    pivot = arr[len(arr) // 2]
    
    # 分割数组
    left = [x for x in arr if x < pivot]      # 小于基准的元素
    middle = [x for x in arr if x == pivot]    # 等于基准的元素
    right = [x for x in arr if x > pivot]      # 大于基准的元素
    
    # 递归排序并合并
    return quicksort(left) + middle + quicksort(right)


# 测试代码
if __name__ == "__main__":
    # 测试用例
    test_arrays = [
        [],
        [1],
        [3, 1, 4, 1, 5, 9, 2, 6, 5, 3, 5],
        [5, 4, 3, 2, 1],
        [1, 2, 3, 4, 5],
        [-3, -1, -4, 0, 2, 1]
    ]
    
    print("快速排序测试结果：")
    for i, arr in enumerate(test_arrays):
        sorted_arr = quicksort(arr)
        print(f"测试 {i+1}: {arr} -> {sorted_arr}")
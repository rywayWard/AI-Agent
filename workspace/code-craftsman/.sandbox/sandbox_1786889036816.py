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
    left = [x for x in arr if x < pivot]
    middle = [x for x in arr if x == pivot]
    right = [x for x in arr if x > pivot]
    
    # 递归排序并合并
    return quicksort(left) + middle + quicksort(right)


# 测试用例
if __name__ == "__main__":
    # 测试数据
    test_cases = [
        [],
        [1],
        [3, 1, 4, 1, 5, 9, 2, 6, 5, 3, 5],
        [5, 4, 3, 2, 1],
        [1, 2, 3, 4, 5],
        [-3, -1, -4, 0, 2, 1]
    ]
    
    print("快速排序测试结果：")
    for i, test_arr in enumerate(test_cases):
        original = test_arr.copy()
        sorted_arr = quicksort(test_arr)
        print(f"测试 {i+1}: {original} -> {sorted_arr}")
        
    # 验证排序正确性
    print("\n验证排序正确性：")
    for i, test_arr in enumerate(test_cases):
        sorted_arr = quicksort(test_arr)
        expected = sorted(test_arr)
        is_correct = sorted_arr == expected
        status = "OK" if is_correct else "FAIL"
        print(f"测试 {i+1}: {status} (期望: {expected}, 实际: {sorted_arr})")
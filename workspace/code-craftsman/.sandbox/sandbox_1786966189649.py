def quicksort(arr):
    """
    快速排序算法实现
    
    参数:
        arr: 待排序的列表
    
    返回:
        排序后的新列表（不修改原列表）
    """
    # 基本情况：空列表或单个元素已有序
    if len(arr) <= 1:
        return arr
    
    # 选择基准元素（这里选择中间元素，避免最坏情况）
    pivot = arr[len(arr) // 2]
    
    # 分割数组：小于、等于、大于基准的元素
    left = [x for x in arr if x < pivot]
    middle = [x for x in arr if x == pivot]
    right = [x for x in arr if x > pivot]
    
    # 递归排序左右两部分，并合并结果
    return quicksort(left) + middle + quicksort(right)


# 测试用例
def test_quicksort():
    """测试快速排序函数"""
    # 测试用例1：普通数组
    test1 = [64, 34, 25, 12, 22, 11, 90]
    result1 = quicksort(test1)
    print(f"原始数组: {test1}")
    print(f"排序结果: {result1}")
    
    # 测试用例2：已排序数组
    test2 = [1, 2, 3, 4, 5]
    result2 = quicksort(test2)
    print(f"已排序数组: {test2} -> {result2}")
    
    # 测试用例3：逆序数组
    test3 = [5, 4, 3, 2, 1]
    result3 = quicksort(test3)
    print(f"逆序数组: {test3} -> {result3}")
    
    # 测试用例4：空数组和单元素
    test4 = []
    result4 = quicksort(test4)
    print(f"空数组: {test4} -> {result4}")
    
    test5 = [42]
    result5 = quicksort(test5)
    print(f"单元素: {test5} -> {result5}")


if __name__ == "__main__":
    test_quicksort()
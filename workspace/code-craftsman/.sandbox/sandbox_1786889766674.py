def bubble_sort(arr):
    """
    冒泡排序算法实现
    
    参数:
        arr: 待排序的列表
    
    返回:
        排序后的新列表（不修改原列表）
    """
    # 创建数组的副本，避免修改原数组
    result = arr.copy()
    n = len(result)
    
    # 外层循环控制排序轮数
    for i in range(n):
        # 标记本轮是否发生交换，用于优化
        swapped = False
        
        # 内层循环进行相邻元素比较和交换
        # 每轮后最大的元素会"冒泡"到末尾，所以范围逐渐缩小
        for j in range(0, n - i - 1):
            if result[j] > result[j + 1]:
                # 交换相邻元素
                result[j], result[j + 1] = result[j + 1], result[j]
                swapped = True
        
        # 如果本轮没有发生交换，说明数组已经有序，可以提前结束
        if not swapped:
            break
    
    return result


# 测试用例
if __name__ == "__main__":
    # 测试用例1：普通数组
    test1 = [64, 34, 25, 12, 22, 11, 90]
    print(f"原始数组: {test1}")
    print(f"排序结果: {bubble_sort(test1)}")
    
    # 测试用例2：已排序数组
    test2 = [1, 2, 3, 4, 5]
    print(f"原始数组: {test2}")
    print(f"排序结果: {bubble_sort(test2)}")
    
    # 测试用例3：逆序数组
    test3 = [5, 4, 3, 2, 1]
    print(f"原始数组: {test3}")
    print(f"排序结果: {bubble_sort(test3)}")
    
    # 测试用例4：包含重复元素
    test4 = [3, 1, 4, 1, 5, 9, 2, 6, 5]
    print(f"原始数组: {test4}")
    print(f"排序结果: {bubble_sort(test4)}")
    
    # 测试用例5：空数组
    test5 = []
    print(f"原始数组: {test5}")
    print(f"排序结果: {bubble_sort(test5)}")
    
    # 测试用例6：单个元素
    test6 = [42]
    print(f"原始数组: {test6}")
    print(f"排序结果: {bubble_sort(test6)}")
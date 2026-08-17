def bubble_sort(arr):
    """
    冒泡排序实现
    时间复杂度：O(n²) 最坏/平均，O(n) 最好（已排序）
    空间复杂度：O(1)
    """
    if not isinstance(arr, list):
        raise TypeError("Input must be a list")
    
    n = len(arr)
    # 创建副本，避免修改原数组
    result = arr.copy()
    
    # 外层循环控制轮数（最多 n-1 轮）
    for i in range(n):
        # 标记本轮是否发生交换，用于优化
        swapped = False
        # 内层循环进行相邻比较，每轮后最大元素“冒泡”到末尾
        # 每轮后末尾 i 个元素已就位，故范围缩小为 n-i-1
        for j in range(0, n - i - 1):
            if result[j] > result[j + 1]:
                # 交换元素
                result[j], result[j + 1] = result[j + 1], result[j]
                swapped = True
        # 若本轮无交换，说明数组已有序，提前退出
        if not swapped:
            break
    
    return result


# 测试用例
if __name__ == "__main__":
    # 测试用例1：普通无序数组
    test1 = [64, 34, 25, 12, 22, 11, 90]
    print(f"输入: {test1}")
    print(f"输出: {bubble_sort(test1)}")
    
    # 测试用例2：已排序数组（验证优化）
    test2 = [1, 2, 3, 4, 5]
    print(f"输入: {test2}")
    print(f"输出: {bubble_sort(test2)}")
    
    # 测试用例3：逆序数组
    test3 = [5, 4, 3, 2, 1]
    print(f"输入: {test3}")
    print(f"输出: {bubble_sort(test3)}")
    
    # 测试用例4：空数组
    test4 = []
    print(f"输入: {test4}")
    print(f"输出: {bubble_sort(test4)}")
    
    # 测试用例5：单元素
    test5 = [42]
    print(f"输入: {test5}")
    print(f"输出: {bubble_sort(test5)}")

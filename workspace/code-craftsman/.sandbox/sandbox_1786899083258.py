def heap_sort(arr):
    """
    堆排序算法实现
    
    时间复杂度：O(n log n)
    空间复杂度：O(1)
    稳定性：不稳定
    
    Args:
        arr: 待排序的列表
    
    Returns:
        排序后的列表（原地排序，也会修改原列表）
    """
    if not arr:
        return arr
    
    n = len(arr)
    
    # 步骤1：构建最大堆
    # 从最后一个非叶子节点开始，向上调整
    # 最后一个非叶子节点的索引是 (n//2 - 1)
    for i in range(n // 2 - 1, -1, -1):
        _heapify(arr, n, i)
    
    # 步骤2：逐个提取元素
    # 从最后一个元素开始，依次与堆顶交换
    for i in range(n - 1, 0, -1):
        # 将堆顶元素（最大值）与当前末尾元素交换
        arr[0], arr[i] = arr[i], arr[0]
        
        # 重新调整剩余元素为最大堆
        # 注意：堆的大小变为 i（因为最后一个元素已经排好序）
        _heapify(arr, i, 0)
    
    return arr


def _heapify(arr, n, i):
    """
    调整以索引i为根的子树为最大堆
    
    Args:
        arr: 数组
        n: 堆的大小
        i: 根节点索引
    """
    largest = i  # 初始化最大值为根节点
    left = 2 * i + 1   # 左子节点索引
    right = 2 * i + 2  # 右子节点索引
    
    # 如果左子节点存在且大于根节点
    if left < n and arr[left] > arr[largest]:
        largest = left
    
    # 如果右子节点存在且大于当前最大值
    if right < n and arr[right] > arr[largest]:
        largest = right
    
    # 如果最大值不是根节点，则交换并继续调整
    if largest != i:
        arr[i], arr[largest] = arr[largest], arr[i]
        _heapify(arr, n, largest)


# 测试用例
if __name__ == "__main__":
    # 测试用例1：普通数组
    test1 = [64, 34, 25, 12, 22, 11, 90]
    print(f"原始数组: {test1}")
    heap_sort(test1)
    print(f"排序后: {test1}")
    
    # 测试用例2：已排序数组
    test2 = [1, 2, 3, 4, 5]
    print(f"\n原始数组: {test2}")
    heap_sort(test2)
    print(f"排序后: {test2}")
    
    # 测试用例3：逆序数组
    test3 = [5, 4, 3, 2, 1]
    print(f"\n原始数组: {test3}")
    heap_sort(test3)
    print(f"排序后: {test3}")
    
    # 测试用例4：单个元素
    test4 = [42]
    print(f"\n原始数组: {test4}")
    heap_sort(test4)
    print(f"排序后: {test4}")
    
    # 测试用例5：空数组
    test5 = []
    print(f"\n原始数组: {test5}")
    heap_sort(test5)
    print(f"排序后: {test5}")
    
    # 测试用例6：包含重复元素
    test6 = [3, 1, 4, 1, 5, 9, 2, 6, 5]
    print(f"\n原始数组: {test6}")
    heap_sort(test6)
    print(f"排序后: {test6}")
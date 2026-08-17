def bubble_sort(arr):
    """
    对列表进行冒泡排序（升序）。
    
    Args:
        arr (list): 待排序的数字列表
    
    Returns:
        list: 排序后的新列表（不修改原列表）
    """
    if not isinstance(arr, list):
        raise TypeError("输入必须是列表")
    
    # 创建副本，避免修改原列表
    sorted_arr = arr.copy()
    n = len(sorted_arr)
    
    # 外层循环控制轮数
    for i in range(n):
        # 标志位：若某轮未发生交换，说明已有序，可提前退出
        swapped = False
        # 内层循环进行相邻比较与交换，每轮将最大元素“冒泡”到末尾
        # 优化：每轮后末尾 i 个元素已就位，无需再比较
        for j in range(0, n - i - 1):
            if sorted_arr[j] > sorted_arr[j + 1]:
                sorted_arr[j], sorted_arr[j + 1] = sorted_arr[j + 1], sorted_arr[j]
                swapped = True
        # 若本轮无交换，提前结束
        if not swapped:
            break
    
    return sorted_arr


# 测试用例
if __name__ == "__main__":
    # 边界测试
    print("空列表:", bubble_sort([]))
    print("单元素:", bubble_sort([42]))
    print("已排序:", bubble_sort([1, 2, 3, 4, 5]))
    print("逆序:", bubble_sort([5, 4, 3, 2, 1]))
    print("含重复:", bubble_sort([3, 1, 4, 1, 5, 9, 2, 6, 5]))

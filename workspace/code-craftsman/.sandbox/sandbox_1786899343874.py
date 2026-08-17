class TreeNode:
    """
    二叉搜索树节点类
    """
    def __init__(self, val=0, left=None, right=None):
        self.val = val
        self.left = left
        self.right = right


def insert_into_bst(root, val):
    """
    将值插入到二叉搜索树中
    """
    if root is None:
        return TreeNode(val)
    
    if val < root.val:
        root.left = insert_into_bst(root.left, val)
    else:
        root.right = insert_into_bst(root.right, val)
    
    return root


def inorder_traversal(root, result):
    """
    中序遍历二叉搜索树，将结果添加到result列表中
    """
    if root is not None:
        inorder_traversal(root.left, result)
        result.append(root.val)
        inorder_traversal(root.right, result)


def binary_tree_sort(arr):
    """
    二叉树排序主函数
    """
    if not arr:
        return []
    
    # 构建二叉搜索树
    root = None
    for val in arr:
        root = insert_into_bst(root, val)
    
    # 中序遍历获取有序结果
    result = []
    inorder_traversal(root, result)
    
    return result


# 测试代码
if __name__ == "__main__":
    # 测试用例
    test_arrays = [
        [64, 34, 25, 12, 22, 11, 90],
        [5, 2, 8, 1, 9],
        [1],
        [],
        [3, 3, 3, 3]
    ]
    
    print("二叉树排序测试结果：")
    for i, arr in enumerate(test_arrays):
        sorted_arr = binary_tree_sort(arr)
        print(f"测试 {i+1}: {arr} -> {sorted_arr}")

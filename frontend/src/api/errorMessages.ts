/**
 * 统一错误码前端提示映射（对齐项目设计说明书 §4.2 / §9.5 / §11.1）
 * 所有业务模块应优先经 getErrorMessage 转换提示文案，不直接裸透传后端异常。
 */

export const ERROR_CODE_MESSAGES: Record<number, string> = {
  // 10xx 认证与授权
  1001: '登录状态已失效，请重新登录。',
  1002: '你没有权限执行该操作或访问当前范围。',
  1003: '当前激活角色不匹配，请切换角色后重试。',

  // 20xx 任务与资源
  2001: '目标任务或文书不存在。',
  2002: '当前任务状态不允许该流转操作。',
  2003: '文书格式不受支持或同一任务下文件名重复。',

  // 30xx 标注域
  3001: '标注内容已在其他会话更新，请刷新最新数据（已保留本地草稿）。',
  3002: '关系存在有向成环或自环，已阻断保存。',
  3003: '切分片段越界或存在区间重叠，请检查起止位置。',

  // 40xx 裁定与冻结
  4001: '当前轮次尚未完成全部差异项裁定，暂不可冻结。',
  4002: '文书已冻结定稿，处于只读状态不可修改。',

  // 50xx 教学域
  5001: '该练习尚未发布，暂不可访问或作答。',
  5002: '你已提交过该练习，不能重复提交。',

  // 90xx 通用
  9001: '系统内部繁忙，请稍后重试。',
  9002: '提交的参数不符合校验要求，请检查输入。',
  9003: 'PDF 自动提取存在异常，已切换为原文人工修正兜底模式。',
};

export function getErrorMessage(code: number | undefined, fallback = '操作失败，请稍后重试'): string {
  if (typeof code === 'number' && code in ERROR_CODE_MESSAGES) {
    return ERROR_CODE_MESSAGES[code];
  }
  return fallback;
}

export function isVersionConflict(code: number | undefined): boolean {
  return code === 3001;
}

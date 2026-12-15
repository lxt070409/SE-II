package com.xilitai.task.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 标注指南版本登记（res_guide）。
 * schema.sql 对该表的注释即「启动时校验 guide_version 存在」，此前没有任何实现，
 * 见 docs/decisions/2026-12-15-A-demo-accounts-and-doc-baseline.md 的 M2 阻塞项处置 B2。
 */
@Mapper
public interface GuideMapper {

    /** 该指南版本是否已在 res_guide 登记。 */
    int countByVersion(@Param("guideVersion") String guideVersion);
}

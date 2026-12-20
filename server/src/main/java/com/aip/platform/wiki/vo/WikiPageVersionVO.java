package com.aip.platform.wiki.vo;

import com.aip.platform.wiki.entity.WikiPageVersion;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 版本历史列表行（版本号、编辑人展示名、编辑时间、修改说明）
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WikiPageVersionVO extends WikiPageVersion {

    private static final long serialVersionUID = 1L;

    /** 编辑人展示名（联查 sys_user） */
    private String editorName;
}

package com.aip.platform.wiki;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMemberMapper;
import com.aip.platform.wiki.service.WikiAccessService;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WikiAccessService 权限规则单测（任务 3.2：五条规则）
 */
class WikiAccessServiceTest extends WikiH2Base {

    private WikiAccessService newService() {
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiSpaceMapper spaceMapper = s.getMapper(WikiSpaceMapper.class);
        WikiSpaceMemberMapper memberMapper = s.getMapper(WikiSpaceMemberMapper.class);
        return new WikiAccessService(spaceMapper, memberMapper);
    }

    @Test
    void nonMemberCanReadPublicSpace() throws Exception {
        seedSpaces();
        loginAs(3L, "lisi", false); // lisi 不是 DEV 成员
        WikiAccessService service = newService();
        assertTrue(service.canRead(1L), "非成员读 PUBLIC 空间应放行");
        assertDoesNotThrow(() -> service.requireRead(1L));
    }

    @Test
    void nonMemberCannotReadPrivateSpace() throws Exception {
        seedSpaces();
        loginAs(1L, "admin", false); // 用一个干净的非成员（admin 降级为非超管）
        // admin(user_id=1) 不是 SEC 成员
        WikiAccessService service = newService();
        assertFalse(service.canRead(2L), "非成员读 PRIVATE 空间应拒绝");
        assertThrows(BusinessException.class, () -> service.requireRead(2L));
    }

    @Test
    void guestCannotWrite() throws Exception {
        seedSpaces();
        loginAs(3L, "lisi", false); // lisi 是 SEC 的 GUEST
        WikiAccessService service = newService();
        assertTrue(service.canRead(2L), "GUEST 读应放行");
        assertThrows(BusinessException.class, () -> service.requireWrite(2L), "GUEST 写应拒绝");
    }

    @Test
    void memberCanWrite() throws Exception {
        seedSpaces();
        loginAs(2L, "zhangwei", false); // zhangwei 是 DEV 的 MEMBER
        WikiAccessService service = newService();
        assertDoesNotThrow(() -> service.requireWrite(1L), "MEMBER 写应放行");
    }

    @Test
    void superAdminAlwaysAllowed() throws Exception {
        seedSpaces();
        loginAs(1L, "admin", true);
        WikiAccessService service = newService();
        assertDoesNotThrow(() -> service.requireRead(1L));
        assertDoesNotThrow(() -> service.requireRead(2L));
        assertDoesNotThrow(() -> service.requireWrite(1L));
        assertDoesNotThrow(() -> service.requireWrite(2L));
        assertDoesNotThrow(() -> service.requireAdmin(1L));
        assertDoesNotThrow(() -> service.requireAdmin(2L));
    }
}

package com.mingliang.user.service;

import com.mingliang.user.entity.Member;
import com.mingliang.user.entity.PointLog;
import com.mingliang.user.mapper.MemberMapper;
import com.mingliang.user.mapper.PointLogMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 积分发放幂等：唯一键冲突按「已处理」返回，且不得重复改余额。
 */
@ExtendWith(MockitoExtension.class)
class MemberServiceTest {

    @Mock
    private MemberMapper memberMapper;

    @Mock
    private PointLogMapper pointLogMapper;

    @Mock
    private AuditService auditService;

    @Test
    void duplicateEarnIsTreatedAsProcessedWithoutChangingBalance() {
        Member member = member(1L, 100);
        when(memberMapper.lock(1L)).thenReturn(member);
        when(pointLogMapper.selectCount(any())).thenReturn(0L);
        when(memberMapper.selectById(1L)).thenReturn(member);
        when(pointLogMapper.insert(any(PointLog.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for key uk_member_biz"));

        Member result = service().earnPoints(1L, 10, "BIZ-1", "消费奖励");

        assertEquals(100, result.getPoints());
        verify(memberMapper, never()).addPoints(anyLong(), anyInt());
    }

    @Test
    void earnWritesLogBeforeTouchingBalance() {
        Member member = member(1L, 100);
        when(memberMapper.lock(1L)).thenReturn(member);
        when(pointLogMapper.selectCount(any())).thenReturn(0L);
        when(pointLogMapper.insert(any(PointLog.class))).thenReturn(1);
        when(memberMapper.addPoints(1L, 10)).thenReturn(1);

        Member result = service().earnPoints(1L, 10, "BIZ-2", "消费奖励");

        assertEquals(110, result.getPoints());
        ArgumentCaptor<PointLog> log = ArgumentCaptor.forClass(PointLog.class);
        verify(pointLogMapper).insert(log.capture());
        assertEquals("BIZ-2", log.getValue().getBizNo());
        assertEquals(110, log.getValue().getBalance());
        verify(memberMapper).addPoints(1L, 10);
    }

    private MemberService service() {
        return new MemberService(memberMapper, pointLogMapper, auditService);
    }

    private Member member(Long id, int points) {
        Member member = new Member();
        member.setId(id);
        member.setPoints(points);
        return member;
    }
}

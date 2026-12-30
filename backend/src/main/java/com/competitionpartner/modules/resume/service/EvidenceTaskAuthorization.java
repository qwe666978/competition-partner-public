package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.mapper.EvidenceAccessMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** One lock order for task access, decisions and the owner's concurrent withdrawal. */
@Service
public class EvidenceTaskAuthorization {
    private final EvidenceAccessMapper tasks;
    private final UserBlockMapper users;
    private final AccountService accounts;

    public EvidenceTaskAuthorization(EvidenceAccessMapper tasks, UserBlockMapper users, AccountService accounts) {
        this.tasks = tasks;
        this.users = users;
        this.accounts = accounts;
    }

    public void role(long actor) {
        accounts.me(actor);
        if (tasks.role(actor) == 0) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EVIDENCE_REVIEW_ROLE_REQUIRED", "当前账号没有审核权限");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public EvidenceAccessMapper.Locked lock(long actor, String id) {
        role(actor);
        if (id == null || !id.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EVIDENCE_REVIEW_INVALID", "请核对审核任务");
        }
        Long owner = tasks.owner(id);
        if (owner == null || owner == actor) throw missing();
        for (long userId : new long[]{Math.min(owner, actor), Math.max(owner, actor)}) {
            var user = users.lockUser(userId);
            if (user == null || !"ACTIVE".equals(user.status())) {
                if (userId == actor) throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "会话已失效");
                throw missing();
            }
        }
        try { accounts.me(owner); } catch (ApiException e) { throw missing(); }
        var row = tasks.lock(id);
        role(actor);
        if (row == null || row.ownerId() != owner) throw missing();
        return row;
    }

    public static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "EVIDENCE_REVIEW_UNAVAILABLE", "未找到当前可访问的审核任务或材料");
    }
}

package com.competitionpartner.modules.auth.service;

/** 真实服务必须显式配置。应用没有查看验证码的后台入口。 */
public interface RecoveryMail {
    boolean enabled();
    boolean deliver(String address,String code,boolean verification);
}

package com.competitionpartner.modules.competition.service;

import java.net.Inet6Address;
import java.net.InetAddress;

/** Conservative public destination policy, not an assertion that a service is official or reachable. */
public final class OutboundAddressPolicy {
    private OutboundAddressPolicy() {}
    public static boolean isPublic(InetAddress address) {
        if (address==null) return false;
        byte[] raw=address.getAddress();
        if (raw.length==4) {
            int a=raw[0]&255,b=raw[1]&255,c=raw[2]&255;
            if (a==0 || a==10 || a==127 || a>=224) return false;
            if (a==100 && b>=64 && b<=127) return false;
            if (a==169 && b==254 || a==172 && b>=16 && b<=31) return false;
            if (a==192 && (b==0 && (c==0 || c==2) || b==88 && c==99 || b==168)) return false;
            if (a==198 && (b==18 || b==19 || b==51 && c==100)) return false;
            return !(a==203 && b==0 && c==113);
        }
        if (raw.length!=16 || (raw[0]&0xe0)!=0x20) return false;
        if (address instanceof Inet6Address v6 && v6.getScopeId()!=0) return false;
        int a=raw[0]&255,b=raw[1]&255,c=raw[2]&255,d=raw[3]&255;
        if (a==0x20 && b==1 && ((c&0xfe)==0 || c==0x0d && d==0xb8)) return false;
        if (a==0x20 && b==2 || a==0x3f && b==0xfe) return false;
        return !(a==0x3f && b==0xff && (c&0xf0)==0);
    }
}

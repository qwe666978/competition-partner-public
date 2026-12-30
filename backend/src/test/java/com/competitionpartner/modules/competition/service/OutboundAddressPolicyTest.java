package com.competitionpartner.modules.competition.service;

import java.net.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OutboundAddressPolicyTest {
    @Test void ordinaryPublicIpv4AndBoundaryNeighborsRemainEligible() throws Exception {
        for(String ip:List.of("1.1.1.1","8.8.8.8","9.9.9.9","11.0.0.1","100.63.255.255","100.128.0.1","172.15.255.255","172.32.0.1","198.17.255.255","198.20.0.1"))
            assertTrue(OutboundAddressPolicy.isPublic(InetAddress.getByName(ip)),ip);
    }
    @Test void allPrivateSharedDocumentationReservedAndMulticastIpv4RangesAreRejected() throws Exception {
        for(String ip:List.of("0.0.0.0","0.255.255.255","10.0.0.0","10.255.255.255","100.64.0.0","100.127.255.255","127.0.0.1","127.255.255.255",
            "169.254.0.0","169.254.255.255","172.16.0.0","172.31.255.255","192.0.0.1","192.0.0.9","192.0.2.1","192.88.99.1","192.168.0.1",
            "198.18.0.0","198.19.255.255","198.51.100.1","203.0.113.1","224.0.0.1","239.255.255.255","240.0.0.1","255.255.255.255"))
            assertFalse(OutboundAddressPolicy.isPublic(InetAddress.getByName(ip)),ip);
    }
    @Test void ordinaryGlobalIpv6CanBeUsedWithoutTreatingTheEntireFamilyAsUnsafe() throws Exception {
        for(String ip:List.of("2606:4700:4700::1111","2001:4860:4860::8888","2a00:1450:4001::1"))
            assertTrue(OutboundAddressPolicy.isPublic(InetAddress.getByName(ip)),ip);
    }
    @Test void localTranslationTunnelProtocolAndDocumentationIpv6AreRejected() throws Exception {
        for(String ip:List.of("::","::1","fc00::1","fdff::1","fe80::1","ff02::1","64:ff9b::0808:0808","64:ff9b:1::1","100::1",
            "2001::1","2001:1::1","2001:1ff:ffff:ffff:ffff:ffff:ffff:ffff","2001:db8::1","2002:7f00:1::1","3ffe::1","3fff::1","3fff:fff:ffff::1","5f00::1"))
            assertFalse(OutboundAddressPolicy.isPublic(InetAddress.getByName(ip)),ip);
    }
    @Test void mappedPrivateIpv4CannotEvadeEitherAddressRepresentation() throws Exception {
        assertFalse(OutboundAddressPolicy.isPublic(InetAddress.getByName("::ffff:192.168.0.1")));
        byte[] bytes=new byte[16];bytes[10]=(byte)255;bytes[11]=(byte)255;bytes[12]=(byte)192;bytes[13]=(byte)168;bytes[15]=1;
        assertFalse(OutboundAddressPolicy.isPublic(Inet6Address.getByAddress(null,bytes,-1)));
    }
    @Test void missingAddressIsNeverInterpretedAsPublic() { assertFalse(OutboundAddressPolicy.isPublic(null)); }
}

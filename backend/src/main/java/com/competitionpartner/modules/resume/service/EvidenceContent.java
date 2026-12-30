package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfparser.PDFParser;
import org.apache.pdfbox.cos.*;
import org.springframework.http.HttpStatus;

/** Content parsing is not an antivirus or a proof of authenticity. Never render uploads inline. */
public final class EvidenceContent {
    public static final int MAX_BYTES=10*1024*1024;
    private EvidenceContent() {}
    public static String validate(byte[] bytes,String declared){
        if(bytes.length==0||bytes.length>MAX_BYTES||declared==null)throw invalid();
        try {
            if("application/pdf".equals(declared)){
                if(bytes.length<12||!new String(bytes,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"))throw invalid();
                try(var source=new RandomAccessReadBuffer(bytes)){
                var parser=new PDFParser(source);
                try(var doc=parser.parse(false)){
                    if(doc.isEncrypted()||doc.getNumberOfPages()<1||doc.getNumberOfPages()>100)throw invalid();
                    var visited=Collections.newSetFromMap(new IdentityHashMap<COSBase,Boolean>());
                    var pending=new ArrayDeque<COSBase>();pending.add(doc.getDocument().getTrailer());
                    var forbidden=Set.of("JS","JavaScript","AA","OpenAction","EmbeddedFiles","EF","Launch","RichMedia","XFA","AcroForm","URI","A");
                    while(!pending.isEmpty()){
                        var node=pending.remove();if(!visited.add(node))continue;if(visited.size()>10000)throw invalid();
                        if(node instanceof COSObject o){var value=o.getObject();if(value!=null)pending.add(value);}
                        else if(node instanceof COSDictionary d){for(var entry:d.entrySet()){if(forbidden.contains(entry.getKey().getName()))throw invalid();if(entry.getValue()!=null)pending.add(entry.getValue());}}
                        else if(node instanceof COSArray a){for(int i=0;i<a.size();i++)pending.add(a.get(i));}
                    }
                }
                }
                return declared;
            }
            if(!Set.of("image/png","image/jpeg").contains(declared))throw invalid();
            try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
                var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw invalid();
                var reader=readers.next();try{
                    reader.setInput(input,true,true);String format=reader.getFormatName();
                    if(!(declared.equals("image/png")&&format.equalsIgnoreCase("png")||declared.equals("image/jpeg")&&format.equalsIgnoreCase("JPEG")))throw invalid();
                    long w=reader.getWidth(0),h=reader.getHeight(0);if(w<1||h<1||w*h>25000000L)throw invalid();
                    if(reader.read(0)==null)throw invalid();
                }finally{reader.dispose();}
            }
            return declared;
        } catch(IOException|IllegalArgumentException e){throw invalid();}
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"EVIDENCE_INVALID","仅接受可解析的PDF/JPEG/PNG，单份最多10MB；PDF不支持加密、活动内容或超过100页，图片最多2500万像素");}
}

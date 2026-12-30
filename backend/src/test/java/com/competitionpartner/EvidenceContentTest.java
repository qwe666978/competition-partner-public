package com.competitionpartner;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.service.*;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
class EvidenceContentTest {
    static byte[] image(String format)throws Exception{var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),format,out);return out.toByteArray();}
    static byte[] pdf(boolean action)throws Exception{try(var d=new PDDocument();var out=new ByteArrayOutputStream()){d.addPage(new PDPage());if(action)d.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('synthetic')"));d.save(out);return out.toByteArray();}}
    @Test void parsesRealPngJpegAndPdf()throws Exception{assertEquals("image/png",EvidenceContent.validate(image("png"),"image/png"));assertEquals("image/jpeg",EvidenceContent.validate(image("jpg"),"image/jpeg"));assertEquals("application/pdf",EvidenceContent.validate(pdf(false),"application/pdf"));}
    @Test void rejectsMismatchFakePdfEmptyOversizeAndActivePdf()throws Exception{for(var bytes:new byte[][]{new byte[0],new byte[EvidenceContent.MAX_BYTES+1],"%PDF-not-really".getBytes(),image("png"),pdf(true)})assertThrows(ApiException.class,()->EvidenceContent.validate(bytes,"application/pdf"));assertThrows(ApiException.class,()->EvidenceContent.validate(image("jpg"),"image/png"));assertThrows(ApiException.class,()->EvidenceContent.validate(image("png"),"text/html"));}
    @TempDir Path directory;
    @Test void privateStoreRejectsTraversalDetectsTamperingAndDisablesNonLocal()throws Exception{
        var local=new MockEnvironment();local.setActiveProfiles("local");var store=new PrivateEvidenceStore(local,directory.toString());String id=java.util.UUID.randomUUID().toString();byte[] bytes=image("png");store.write(id,bytes);assertArrayEquals(bytes,store.read(id,bytes.length,PrivateEvidenceStore.digest(bytes)));assertThrows(ApiException.class,()->store.read("../outside",1,"x"));Files.write(directory.resolve(id+".bin"),new byte[]{1});assertThrows(IOException.class,()->store.read(id,bytes.length,PrivateEvidenceStore.digest(bytes)));assertThrows(ApiException.class,()->new PrivateEvidenceStore(new MockEnvironment(),directory.toString()).write(java.util.UUID.randomUUID().toString(),bytes));
    }
}

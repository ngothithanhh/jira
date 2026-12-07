package com.example.jira.service.impl;

import com.example.jira.dto.account.AvatarRequests;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import javax.imageio.*;
import javax.imageio.stream.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Base64;

@Component
public class AvatarImageCodec {
    /** Ảnh từ form đã thu nhỏ nhưng BE vẫn kiểm byte/kích thước thật trước giải mã pixel.
     * Chỉ nhận JPEG tối đa128KiB/1024x1024; mã hóa lại256x256 để bỏ metadata/nội dung đính kèm.
     * Trả Base64 JPEG thuần để lưu DB, không trả URL từ request và không ghi file lên đĩa.
     */
    public String normalize(String input) {
        if(input==null||!input.startsWith(AvatarRequests.PREFIX)||input.length()>174787)throw invalid();
        String text=input.substring(AvatarRequests.PREFIX.length());
        if(text.isEmpty()||!text.matches("[A-Za-z0-9+/]+={0,2}"))throw invalid();
        byte[] bytes;
        try { bytes=Base64.getDecoder().decode(text); } catch(IllegalArgumentException error){throw invalid();}
        if(bytes.length==0||bytes.length>AvatarRequests.MAX_IMAGE_BYTES||!Base64.getEncoder().encodeToString(bytes).equals(text))throw invalid();
        try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))){
            var readers=ImageIO.getImageReaders(stream);if(!readers.hasNext())throw invalid();
            var reader=readers.next();
            BufferedImage source;
            try{
                reader.setInput(stream,true,true);
                if(!"JPEG".equalsIgnoreCase(reader.getFormatName()))throw invalid();
                int width=reader.getWidth(0),height=reader.getHeight(0);
                if(width<1||height<1||width>1024||height>1024)throw invalid();
                source=reader.read(0);if(source==null)throw invalid();
            }finally{reader.dispose();}
            // Ảnh đầu ra chỉ chứa pixel vừa đọc; cắt giữa và bỏ EXIF/profiles của đầu vào.
            var target=new BufferedImage(256,256,BufferedImage.TYPE_INT_RGB);
            var graphics=target.createGraphics();
            try{
                graphics.setColor(Color.WHITE);graphics.fillRect(0,0,256,256);
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                int side=Math.min(source.getWidth(),source.getHeight()),x=(source.getWidth()-side)/2,y=(source.getHeight()-side)/2;
                graphics.drawImage(source,0,0,256,256,x,y,x+side,y+side,null);
            }finally{graphics.dispose();source.flush();}
            var output=new ByteArrayOutputStream();var writer=ImageIO.getImageWritersByFormatName("JPEG").next();
            try(var imageOutput=new MemoryCacheImageOutputStream(output)){
                writer.setOutput(imageOutput);var options=writer.getDefaultWriteParam();options.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);options.setCompressionQuality(.85f);
                writer.write(null,new IIOImage(target,null,null),options);imageOutput.flush();
            }finally{writer.dispose();target.flush();}
            if(output.size()>AvatarRequests.MAX_IMAGE_BYTES)throw invalid();
            return Base64.getEncoder().encodeToString(output.toByteArray());
        }catch(IOException|IllegalArgumentException error){throw invalid();}
    }
    private ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Ảnh đại diện cần là JPEG hợp lệ tối đa128KiB, kích thước không quá1024x1024.");}
}

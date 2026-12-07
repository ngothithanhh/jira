package com.example.jira.regression;

import com.example.jira.dto.account.AvatarRequests;
import com.example.jira.service.impl.AvatarImageCodec;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Base64;
import static org.assertj.core.api.Assertions.*;

class AvatarImageCodecRegressionTest {
    AvatarImageCodec codec=new AvatarImageCodec();
    String image(int width,int height,String format)throws IOException{var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);var out=new ByteArrayOutputStream();ImageIO.write(image,format,out);return AvatarRequests.PREFIX+Base64.getEncoder().encodeToString(out.toByteArray());}
    @Test void jpegIsDecodedCroppedAndReencodedTo256Square()throws Exception{String encoded=codec.normalize(image(70,40,"JPEG"));var decoded=ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(encoded)));assertThat(decoded.getWidth()).isEqualTo(256);assertThat(decoded.getHeight()).isEqualTo(256);assertThat(Base64.getDecoder().decode(encoded).length).isLessThanOrEqualTo(AvatarRequests.MAX_IMAGE_BYTES);}
    @Test void oversizedDimensionsStopBeforePixelRead()throws Exception{assertThatThrownBy(()->codec.normalize(image(1025,1,"JPEG"))).isInstanceOf(ResponseStatusException.class);}
    @Test void pngPretendingToBeJpegAndMalformedBase64AreRejected()throws Exception{String png=image(10,10,"PNG");for(String value:new String[]{png,"data:image/svg+xml;base64,PHN2Zz4=",AvatarRequests.PREFIX+"a",AvatarRequests.PREFIX+"AAAA",AvatarRequests.PREFIX+"====",AvatarRequests.PREFIX+"A".repeat(175000)})assertThatThrownBy(()->codec.normalize(value)).isInstanceOf(ResponseStatusException.class);}
}

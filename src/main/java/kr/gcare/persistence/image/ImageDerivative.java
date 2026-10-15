package kr.gcare.persistence.image;

import java.util.Date;
import java.util.UUID;
import javax.persistence.*;

/** Encrypted resized copy of an uploaded image. The original file stays unchanged in its own table. */
@Entity
@Table(name="gcare_image_derivative",uniqueConstraints=@UniqueConstraint(name="uk_image_derivative_variant",columnNames={"owner_kind","owner_ref","variant"}))
public class ImageDerivative {
 @Id @Column(name="derivative_id",length=36,updatable=false) private String derivativeId;
 @Column(name="owner_kind",nullable=false,length=32,updatable=false) private String ownerKind;
 @Column(name="owner_ref",nullable=false,length=36,updatable=false) private String ownerRef;
 @Column(name="variant",nullable=false,length=16,updatable=false) private String variant;
 @Column(name="media_type",nullable=false,length=64,updatable=false) private String mediaType;
 @Column(name="width",nullable=false,updatable=false) private int width;
 @Column(name="height",nullable=false,updatable=false) private int height;
 @Column(name="byte_size",nullable=false,updatable=false) private long byteSize;
 @Column(name="content_checksum",nullable=false,length=64,updatable=false) private String checksum;
 @Lob @Column(name="content_enc",nullable=false,updatable=false) private byte[] content;
 @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
 protected ImageDerivative(){ }
 public ImageDerivative(String ownerKind,String ownerRef,String variant,String mediaType,int width,int height,long size,String checksum,byte[] content){
  derivativeId=UUID.randomUUID().toString();this.ownerKind=ownerKind;this.ownerRef=ownerRef;this.variant=variant;this.mediaType=mediaType;this.width=width;this.height=height;byteSize=size;this.checksum=checksum;this.content=content.clone();createdAt=new Date();
 }
 public String getDerivativeId(){return derivativeId;}
 public String getVariant(){return variant;}
 public String getMediaType(){return mediaType;}
 public int getWidth(){return width;}
 public int getHeight(){return height;}
 public long getByteSize(){return byteSize;}
 public String getChecksum(){return checksum;}
 public byte[] getContent(){return content.clone();}
}

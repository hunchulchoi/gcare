package kr.gcare.persistence.voucher;

import java.util.Date;
import javax.persistence.*;

@Entity
@Table(name="gcare_voucher_category")
public class VoucherCategory {
    @Id @Column(name="category_code",length=64,updatable=false) private String code;
    @Column(nullable=false,length=128) private String name;
    @Version @Column(nullable=false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="archived_at") private Date archivedAt;
    protected VoucherCategory() { }
    public VoucherCategory(String code,String name) { this.code=code;replace(name); }
    public void replace(String name) { this.name=name;updatedAt=new Date(); }
    public void archive() { archivedAt=new Date();updatedAt=new Date(archivedAt.getTime()); }
    public String getCode(){return code;}
    public String getName(){return name;}
    public boolean isActive(){return archivedAt==null;}
    public Long getRevision(){return revision;}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
    public Date getArchivedAt(){return archivedAt==null?null:new Date(archivedAt.getTime());}
    public String getStatus(){return archivedAt!=null?"ARCHIVED":"STORED";}
}

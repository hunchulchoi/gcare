package kr.gcare.persistence.review;

import java.util.Date;
import javax.persistence.*;

@Entity
@Table(name="gcare_review_category")
public class ReviewCategoryDef {
    @Id @Column(name="category_code",length=64,updatable=false) private String code;
    @Column(nullable=false,length=128) private String name;
    @Column(name="target_kind",nullable=false,length=16) private String targetKind;
    @Column(nullable=false) private boolean active;
    @Version @Column(nullable=false) private Long revision;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="updated_at",nullable=false) private Date updatedAt;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="archived_at") private Date archivedAt;
    protected ReviewCategoryDef() { }
    public ReviewCategoryDef(String code,String name,String kind) { this.code=code;replace(name,kind); }
    public void replace(String name,String kind) { this.name=name;targetKind=kind;updatedAt=new Date(); }
    public void archive() { archivedAt=new Date();updatedAt=new Date(archivedAt.getTime()); }
    public void apply() { active=true;updatedAt=new Date(); }
    public String getCode(){return code;}
    public String getName(){return name;}
    public String getTargetKind(){return targetKind;}
    public boolean isActive(){return active;}
    public Long getRevision(){return revision;}
    public Date getUpdatedAt(){return new Date(updatedAt.getTime());}
    public Date getArchivedAt(){return archivedAt==null?null:new Date(archivedAt.getTime());}
    public String getStatus(){return archivedAt!=null?"ARCHIVED":active?"APPLIED":"DRAFT";}
}

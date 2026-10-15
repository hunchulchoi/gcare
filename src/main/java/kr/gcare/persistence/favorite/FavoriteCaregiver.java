package kr.gcare.persistence.favorite;

import java.util.Date;
import javax.persistence.*;

/** A USER's saved caregiver. Only the pair (member, caregiver) matters; the row id is a surrogate. Rows are never updated. */
@Entity @Table(name="gcare_favorite_caregiver",uniqueConstraints=@UniqueConstraint(name="uk_favorite_member_caregiver",columnNames={"member_id","caregiver_id"}))
public class FavoriteCaregiver {
    @Id @Column(name="favorite_id",length=36,updatable=false) private String favoriteId;
    @Column(name="member_id",nullable=false,length=255,updatable=false) private String memberId;
    @Column(name="caregiver_id",nullable=false,length=255,updatable=false) private String caregiverId;
    @Temporal(TemporalType.TIMESTAMP) @Column(name="created_at",nullable=false,updatable=false) private Date createdAt;
    protected FavoriteCaregiver(){}
    public FavoriteCaregiver(String id,String member,String caregiver){favoriteId=id;memberId=member;caregiverId=caregiver;createdAt=new Date();}
    public String getFavoriteId(){return favoriteId;}public String getMemberId(){return memberId;}public String getCaregiverId(){return caregiverId;}
    public Date getCreatedAt(){return new Date(createdAt.getTime());}
}

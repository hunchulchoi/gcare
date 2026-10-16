package kr.gcare.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberRole;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class NavigationCatalog {
    private final AccessPolicy policy;
    private final Map<MemberRole, List<String>> menus = new EnumMap<>(MemberRole.class);
    private final Map<MemberRole, List<String[]>> headerGroups = new EnumMap<>(MemberRole.class);

    @Autowired public NavigationCatalog(AccessPolicy policy) {
        this.policy = policy;
        menus.put(MemberRole.USER, Arrays.asList("동의 관리", "돌봄·아이정보", "돌보미 찾기", "관심 돌보미", "신청 내역", "만족도·후기", "바우처 청구", "입금계좌 관리"));
        menus.put(MemberRole.CAREGIVER, Arrays.asList("동의 관리", "프로필·심사", "증빙 관리", "일정 캘린더", "받은 신청", "활동 실적"));
        menus.put(MemberRole.ADMIN, Arrays.asList("돌보미 심사", "심사 기준·공개 범위", "프로필 공개 범위", "돌보미 현황", "심사 만료자", "수요자 현황",
            "매칭 내역", "돌보미 일정", "활동 실적·만족도·후기", "바우처 지원 분류·금액규칙", "지원 대상자 명단", "바우처 청구 현황", "운영 통계·엑셀", "발송 템플릿 작성본", "발송 업무 이벤트", "알림 발송 이력", "동의 이력"));
        // Header main menu groups: first entry is the group label, the rest are menu names resolved through linksFor.
        headerGroups.put(MemberRole.USER, Arrays.asList(
            new String[] {"돌봄 신청", "아이정보 관리", "돌봄 수요 관리", "돌보미 찾기", "관심 돌보미", "신청 내역"},
            new String[] {"이용 후 관리", "만족도·후기", "바우처 청구", "입금계좌 관리"},
            new String[] {"내 정보", "동의 관리"}));
        headerGroups.put(MemberRole.CAREGIVER, Arrays.asList(
            new String[] {"활동 준비", "프로필·심사", "증빙 관리", "일정 캘린더"},
            new String[] {"돌봄 활동", "받은 신청", "활동 실적"},
            new String[] {"내 정보", "동의 관리"}));
        headerGroups.put(MemberRole.ADMIN, Arrays.asList(
            new String[] {"돌보미 관리", "돌보미 심사", "심사 기준·공개 범위", "프로필 공개 범위", "돌보미 현황", "심사 만료자", "돌보미 일정"},
            new String[] {"매칭·이용", "수요자 현황", "매칭 내역", "활동 실적·만족도·후기"},
            new String[] {"바우처", "바우처 지원 분류·금액규칙", "지원 대상자 명단", "바우처 청구 현황"},
            new String[] {"알림·통계", "발송 템플릿 작성본", "발송 업무 이벤트", "알림 발송 이력", "운영 통계·엑셀", "동의 이력"}));
    }

    public Map<String,String> linksFor(MemberRole role) {
        Map<String,String> links=new LinkedHashMap<>();
        if(role==MemberRole.ADMIN){
            links.put("동의 이력","/admin/consents");links.put("돌보미 심사","/admin/profile-submissions");
            links.put("심사 기준·공개 범위","/admin/review-categories");links.put("돌보미 일정","/admin/calendar");
            links.put("프로필 공개 범위","/admin/profile-visibility");
            links.put("바우처 지원 분류·금액규칙","/admin/voucher-categories");links.put("지원 대상자 명단","/admin/voucher-eligible-users");links.put("바우처 청구 현황","/admin/voucher-claims");links.put("발송 업무 이벤트","/admin/notification-events");
            links.put("발송 템플릿 작성본","/admin/notification-templates");
            links.put("매칭 내역","/admin/match-requests");
            links.put("활동 실적·만족도·후기","/admin/activity-reviews");
            links.put("알림 발송 이력","/admin/notification-dispatches");
            links.put("심사 만료자","/admin/review-expiries");
            links.put("운영 통계·엑셀","/admin/statistics");
            links.put("돌보미 현황","/admin/caregivers");links.put("수요자 현황","/admin/care-users");
        }else if(role==MemberRole.CAREGIVER){
            links.put("동의 관리","/account/consents");links.put("프로필·심사","/caregiver/profile");
            links.put("증빙 관리","/caregiver/credentials");links.put("일정 캘린더","/caregiver/calendar");
            links.put("받은 신청","/caregiver/match-requests");
            links.put("활동 실적","/caregiver/activity-reports");
        }else if(role==MemberRole.USER){
            links.put("동의 관리","/account/consents");
            links.put("아이정보 관리","/user/children");
            links.put("돌봄 수요 관리","/user/care-demands");
            links.put("돌보미 찾기","/user/caregivers");
            links.put("관심 돌보미","/user/favorite-caregivers");
            links.put("신청 내역","/user/match-requests");
            links.put("만족도·후기","/user/satisfaction-reviews");
            links.put("바우처 청구","/user/voucher-claims");
            links.put("입금계좌 관리","/user/voucher-account");
        }
        return Collections.unmodifiableMap(links);
    }

    public List<Map<String,Object>> sectionsFor(Authentication authentication){
        List<Map<String,Object>> result=new ArrayList<>();
        for(WorkspaceLink workspace:workspacesFor(authentication)){
            Map<String,Object> section=new LinkedHashMap<>();
            section.put("label",workspace.getLabel());section.put("path",workspace.getPath());
            section.put("menus",menusFor(workspace.role));section.put("menuLinks",linksFor(workspace.role));
            section.put("childManagement",workspace.role==MemberRole.USER);
            result.add(Collections.unmodifiableMap(section));
        }
        return Collections.unmodifiableList(result);
    }

    /** Grouped header menu for the signed-in roles: [{label, items:[{label, path}]}]. Empty for anonymous visitors. */
    public List<Map<String,Object>> headerMenusFor(Authentication authentication){
        List<Map<String,Object>> result=new ArrayList<>();
        if(authentication==null)return Collections.unmodifiableList(result);
        for(WorkspaceLink workspace:workspacesFor(authentication)){
            Map<String,String> links=linksFor(workspace.role);
            for(String[] group:headerGroups.get(workspace.role)){
                List<Map<String,String>> items=new ArrayList<>();
                for(int i=1;i<group.length;i++){
                    String path=links.get(group[i]);
                    if(path==null)continue;
                    Map<String,String> item=new LinkedHashMap<>();item.put("label",group[i]);item.put("path",path);
                    items.add(Collections.unmodifiableMap(item));
                }
                if(items.isEmpty())continue;
                Map<String,Object> entry=new LinkedHashMap<>();entry.put("label",group[0]);entry.put("items",Collections.unmodifiableList(items));
                result.add(Collections.unmodifiableMap(entry));
            }
        }
        return Collections.unmodifiableList(result);
    }

    public List<String> menusFor(MemberRole role) {
        List<String> entries = menus.get(role);
        return entries == null ? Collections.emptyList() : Collections.unmodifiableList(entries);
    }

    public List<WorkspaceLink> workspacesFor(Authentication authentication) {
        List<WorkspaceLink> result = new ArrayList<>();
        if (policy.hasRole(authentication, "USER")) result.add(new WorkspaceLink(MemberRole.USER,"이용자", "/user"));
        if (policy.hasRole(authentication, "CAREGIVER")) result.add(new WorkspaceLink(MemberRole.CAREGIVER,"돌보미", "/caregiver"));
        if (policy.hasRole(authentication, "ADMIN")) result.add(new WorkspaceLink(MemberRole.ADMIN,"관리자", "/admin"));
        return Collections.unmodifiableList(result);
    }

    public static final class WorkspaceLink {
        private final MemberRole role;
        private final String label;
        private final String path;
        public WorkspaceLink(MemberRole role,String label, String path) { this.role=role;this.label = label; this.path = path; }
        public String getLabel() { return label; }
        public String getPath() { return path; }
    }
}

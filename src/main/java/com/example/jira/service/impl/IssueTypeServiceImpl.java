package com.example.jira.service.impl;
import com.example.jira.dto.issue.issue_type.*;
import com.example.jira.entity.IssueType;
import com.example.jira.mapper.IssueTypeMapper;
import com.example.jira.repository.*;
import com.example.jira.security.GlobalSecurity;
import com.example.jira.service.IssueTypeService;
import com.example.jira.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.List;

@Service @RequiredArgsConstructor
public class IssueTypeServiceImpl implements IssueTypeService {
    private final IssueTypeRepository issueTypeRepository;
    private final GlobalSecurity globalSecurity;
    private final ProjectIssueTypeRepository projectIssueTypeRepository;
    private final IssueRepository issueRepository;

    /** Danh mục dùng chung cho các project; chỉ đọc tên/ID, không có usage count giả hoặc quyền sửa từ project role. */
    @Override @Transactional(readOnly=true)
    public List<IssueTypeResponse> getAllIssueTypes(){return issueTypeRepository.findAll().stream().map(IssueTypeMapper::toResponse).toList();}

    /** Admin tạo loại toàn hệ thống từ typeName; tên chuẩn hóa theo giới hạn cột50, DB unique chặn cả hai tạo đồng thời. */
    @Override @Transactional
    public IssueTypeResponse createIssueType(IssueTypeRequest request){
        globalSecurity.assertSystemAdmin();String name=name(request);
        // Task được khởi tạo sẵn; chặn biến thể hoa/thường tạo nhiều mặc định.
        if(task(name))throw new ConflictException("Task là loại mặc định của hệ thống");
        if(issueTypeRepository.existsByTypeName(name))throw new ConflictException("Tên loại công việc đã có");
        var row=new IssueType();row.setTypeName(name);
        return IssueTypeMapper.toResponse(issueTypeRepository.saveAndFlush(row));
    }

    /** id là issue_types.issue_type_id, không phải projectId; đổi tên giữ toàn bộ liên kết project/issue. */
    @Override @Transactional
    public IssueTypeResponse updateIssueType(int id,IssueTypeRequest request){
        globalSecurity.assertSystemAdmin();String name=name(request);
        var row=issueTypeRepository.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy Issue Type"));
        // Giữ tên Task và chặn đổi loại khác thành Task; ID/loại của issue cũ không đổi.
        if(task(row.getTypeName())&&!row.getTypeName().equals(name)||!task(row.getTypeName())&&task(name))
            throw new ConflictException("Không thể đổi tên loại mặc định Task");
        if(issueTypeRepository.existsByTypeNameAndIssueTypeIdNot(name,id))throw new ConflictException("Tên loại công việc đã có");
        row.setTypeName(name);return IssueTypeMapper.toResponse(issueTypeRepository.saveAndFlush(row));
    }

    /** Admin xóa loại chưa có issue; dọn liên kết gán legacy cùng transaction, FK chặn lượt tạo issue đồng thời. */
    @Override @Transactional
    public void deleteIssueType(int id){
        globalSecurity.assertSystemAdmin();
        var type=issueTypeRepository.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy Issue Type"));
        // Task luôn giữ lại. Kiểm issue trước dọn liên kết; lỗi sau đó rollback toàn bộ.
        if(task(type.getTypeName()))throw new ConflictException("Không thể xóa loại mặc định Task");
        if(issueRepository.existsByIssueType_IssueTypeId(id))throw new ConflictException("Loại công việc đang có công việc sử dụng");
        projectIssueTypeRepository.deleteLegacyLinks(id);
        if(issueTypeRepository.deleteCatalogRow(id)==0)throw new NotFoundException("Không tìm thấy Issue Type");
    }
    /** Nhận diện loại mặc định từ tên DB/request; không gắn cứng ID khác nhau giữa các môi trường. */
    private boolean task(String name){return name!=null&&"Task".equalsIgnoreCase(name.trim());}
    /** Service kiểm cả caller nội bộ không đi qua Bean Validation; trả400 trước ghi tên rỗng/quá dài. */
    private String name(IssueTypeRequest request){
        if(request==null||request.getTypeName()==null||request.getTypeName().trim().isEmpty()||request.getTypeName().trim().length()>50)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Tên loại công việc cần 1..50 ký tự");
        return request.getTypeName().trim();
    }
}

package com.filemate.server.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.filemate.server.domain.po.FmRefreshToken;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface FmRefreshTokenMapper extends BaseMapper<FmRefreshToken> {

    /**
     * 按 token 哈希查找有效的 Refresh Token（未撤销、未过期）。
     */
    @Select("SELECT * FROM fm_refresh_token WHERE token_hash = #{hash} AND revoked_at IS NULL AND expires_at > NOW(3)")
    FmRefreshToken findActiveByHash(@Param("hash") String hash);
}

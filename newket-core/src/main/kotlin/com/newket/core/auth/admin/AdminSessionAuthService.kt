package com.newket.core.auth.admin


import com.newket.core.exception.AdminException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.rememberme.TokenBasedRememberMeServices
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.stereotype.Service

@Service
class AdminSessionAuthService(
    private val authenticationManager: AuthenticationManager,
    private val adminUserRepository: AdminUserRepository,
    private val rememberMeServices: TokenBasedRememberMeServices
) {

    fun login(
        username: String,
        password: String,
        request: HttpServletRequest,
        response: HttpServletResponse
    ): AdminUserInfo {
        try {
            val authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken(username, password)
            )

            SecurityContextHolder.getContext().authentication = authentication

            val session = request.getSession(true)
            session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                SecurityContextHolder.getContext()
            )

            val adminUserDetails = authentication.principal as AdminUserDetails
            val adminUserInfo = adminUserDetails.getAdminUserInfo()

            adminUserRepository.updateLastLoginAt(adminUserInfo.username)
            rememberMeServices.loginSuccess(request, response, authentication)

            return adminUserInfo
        } catch (e: Exception) {
            throw AdminException.AdminUserNotFoundException()
        }
    }

    fun logout(request: HttpServletRequest, response: HttpServletResponse) {
        rememberMeServices.logout(request, response, null)
        request.getSession(false)?.invalidate()
        SecurityContextHolder.clearContext()
    }
}
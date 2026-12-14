package com.xilitai.common.security;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * 把请求头携带的当前认证上下文注入 Controller 参数（类型 {@link AuthUserContext}）。
 * 未认证时为 null；业务方法再按需断言。
 */
public class AuthUserArgumentResolver implements HandlerMethodArgumentResolver {

    static final String REQUEST_ATTR = AuthUserArgumentResolver.class.getName() + ".AUTH";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return AuthUserContext.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        return webRequest.getAttribute(REQUEST_ATTR, NativeWebRequest.SCOPE_REQUEST);
    }
}

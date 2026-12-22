FROM nginx:alpine

RUN apk add --no-cache apache2-utils

ENV PORT=8080 \
    NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1 \
    NGINX_ENVSUBST_FILTER="^(PORT|CRM_BACKEND_URL|NGINX_LOCAL_RESOLVERS)$"

COPY index.html /usr/share/nginx/html/index.html
COPY css/ /usr/share/nginx/html/css/
COPY js/ /usr/share/nginx/html/js/
COPY default.conf.template /etc/nginx/templates/default.conf.template
COPY gateway.conf.template /etc/nginx/crm-templates/default.conf.template
COPY --chmod=755 18-crm-gateway.envsh /docker-entrypoint.d/

EXPOSE 8080
CMD ["nginx", "-g", "daemon off;"]

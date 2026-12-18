# 단일 EC2 백엔드 배포

CodeDeploy의 EC2/On-Premises 배포 그룹은 대상 EC2 한 대를 지정하고 `In-place`와 `Without load balancer`로 설정합니다. EC2에서 CodeDeploy Agent, Docker Compose v2, AWS CLI, `curl`, `jq`, `flock`을 사용할 수 있어야 합니다.

GitHub의 `production` 환경에는 `AWS_DEPLOY_ROLE_ARN`, `CODEDEPLOY_ARTIFACT_BUCKET`, `CODEDEPLOY_APPLICATION`, `CODEDEPLOY_DEPLOYMENT_GROUP`을 설정합니다. `CODEDEPLOY_ARTIFACT_BUCKET`에는 버킷 이름만 입력합니다. 배포 역할에 해당 버킷의 `deploy/` 경로로 업로드하고 해당 CodeDeploy 그룹에서 배포를 요청·조회할 권한을 부여합니다. EC2 인스턴스 역할에는 배포 번들 읽기와 ECR 이미지 풀 권한을 부여합니다. 배포 버킷과 EC2는 같은 리전에 두고, 필요한 이전 번들과 ECR 다이제스트를 보관합니다.

## 서버 설정

- `/opt/kkagong/.env`에 기존 DB의 `DB_SCHEMA_NAME`, `DB_USERNAME`, `DB_PASSWORD`와 WAS 설정을 둡니다. `DB_URL`의 DB 호스트는 Compose 서비스 이름인 `db`입니다. `KKAGONG_POSTGRES_VOLUME`에는 서버에 이미 존재하는 PostgreSQL 18 데이터 볼륨 이름을 넣습니다. 기존 Compose에서 볼륨을 옮기는 첫 배포에서는 이전 DB 컨테이너를 먼저 정상 종료해야 합니다.
- Nginx는 `/opt/kkagong/tls/fullchain.pem`과 `privkey.pem`을 사용합니다. 다른 디렉터리를 사용하면 서버 `.env`에 `KKAGONG_TLS_DIR`을 지정합니다. 외부에는 기본적으로 80·443 포트를 열고 배포용 포트 18080~18082는 루프백에만 바인딩합니다.
- 기본 Compose 프로젝트 이름은 `kkagong-production`입니다. 기존 Docker 네트워크와 기본 서브넷이 겹치면 서버 `.env`의 `KKAGONG_NETWORK_SUBNET`과 `KKAGONG_NGINX_IP`를 함께 설정합니다.

## 전환과 복구

새 버전은 대기 WAS에 배치합니다. DB를 포함한 readiness 검사가 성공하면 Nginx를 reload하고 새 슬롯을 경유하는지 확인합니다. 전환 검사에 실패하면 기존 라우팅을 복구합니다. 성공하면 Nginx 구 워커가 요청을 마칠 시간을 준 뒤 이전 WAS를 정상 종료합니다. 이전 버전으로 수동 복구할 때는 이전 CodeDeploy 리비전을 다시 배포하거나 배포 번들 디렉터리에서 `bash deploy.sh <이전 ECR 이미지 다이제스트 URI>`를 실행합니다.

공유 DB의 Flyway 변경은 기존 WAS와 새 WAS에서 모두 호환돼야 합니다. 전환 때 기존 STOMP 연결은 재접속해야 하며, 두 WAS 간의 타이머·좌석·방문 상태 인계와 스케줄러 리더 선출은 별도 기능입니다.

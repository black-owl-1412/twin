// Twin in Jenkins: the same four stages and commands as .gitlab-ci.yml.
//
// Expects an agent with Docker and Java 21, an Ollama server the agent can reach, and the GitLab plugin,
// which triggers the build on merge requests and sets the gitlabMergeRequest* variables used below.
// Credentials come from the Jenkins credentials store, never from the repository:
//   gitlab-token     secret text: GitLab project access token with the "api" scope (MR note)
//   registry-login   username/password for the image registry
pipeline {
    agent any

    environment {
        REGISTRY = 'registry.example.com/twin'
        BASELINE_IMAGE = "${REGISTRY}/payment-service:release"
        CANDIDATE_IMAGE = "${REGISTRY}/payment-service:mr-${env.gitlabMergeRequestIid}-${env.GIT_COMMIT?.take(8)}"
        LLM_BASE_URL = 'http://ollama:11434/v1'
        LLM_MODEL = 'llama3.2:3b'
    }

    options {
        timeout(time: 60, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '30'))
    }

    stages {
        // 1. Unit tests and the Testcontainers integration tests (they use the agent's Docker).
        stage('test') {
            steps {
                sh './mvnw -B verify'
            }
        }

        // 2. The merge request's version of payment-service, pushed so twin can pull it.
        stage('build') {
            steps {
                withCredentials([usernamePassword(credentialsId: 'registry-login',
                        usernameVariable: 'REGISTRY_USER', passwordVariable: 'REGISTRY_PASSWORD')]) {
                    sh '''
                        echo "$REGISTRY_PASSWORD" | docker login -u "$REGISTRY_USER" --password-stdin "${REGISTRY%%/*}"
                        docker build -f payment-service/Dockerfile -t "$CANDIDATE_IMAGE" .
                        docker push "$CANDIDATE_IMAGE"
                    '''
                }
            }
        }

        // 3. Replay the corpus through both versions and label the differences. A regression (exit 1)
        //    is kept for the report stage so the summary is posted first; exit 2 fails here.
        stage('twin') {
            steps {
                sh '''
                    git fetch -q origin "$gitlabTargetBranch"
                    git diff "origin/$gitlabTargetBranch...HEAD" > mr.diff
                    printf '%s\\n\\n%s\\n' "$gitlabMergeRequestTitle" "$gitlabMergeRequestDescription" > ticket.md
                    java -jar corpus/target/corpus.jar --seed 42 --count 1000 --out corpus/files
                    set +e
                    java -jar twin/target/twin.jar run --baseline "$BASELINE_IMAGE" --candidate "$CANDIDATE_IMAGE" \\
                        --corpus corpus/files --out results/report.json --mr-diff mr.diff --ticket ticket.md \\
                        --approvals twin-approvals.json
                    echo $? > results/twin-exit-code
                    test "$(cat results/twin-exit-code)" != 2
                '''
            }
        }

        // 4. Post the summary on the merge request, then fail if twin found a probable regression.
        stage('report') {
            environment {
                GITLAB_TOKEN = credentials('gitlab-token')
                CI_API_V4_URL = "${env.gitlabSourceRepoHomepage?.replaceAll('/[^/]+/[^/]+$', '')}/api/v4"
                CI_PROJECT_ID = "${env.gitlabMergeRequestTargetProjectId}"
                CI_MERGE_REQUEST_IID = "${env.gitlabMergeRequestIid}"
            }
            steps {
                sh 'java -jar twin/target/twin.jar note --summary results/summary.md'
                script {
                    if (readFile('results/twin-exit-code').trim() == '1') {
                        error 'Twin found a probable regression: see the merge request note and results/report.json.'
                    }
                }
            }
        }
    }

    post {
        always {
            archiveArtifacts artifacts: 'results/**', allowEmptyArchive: true
        }
    }
}

package com.pfa.droneplanner.ai.service;

import com.pfa.droneplanner.ai.model.AgentResponse;
import com.pfa.droneplanner.ai.repository.AgentRepository;

/**
 * Service métier pour communiquer avec l'Agent IA.
 *
 * Aucune dépendance directe avec le DJI SDK.
 */
public final class AgentService {

    public interface AgentServiceCallback {

        void onSuccess(AgentResponse response);

        void onError(
                String message,
                Throwable error
        );
    }


    private final AgentRepository repository;


    public AgentService(
            String backendBaseUrl
    ) {

        repository =
                new AgentRepository(
                        backendBaseUrl
                );
    }


    public void sendMessage(
            String message,
            AgentServiceCallback callback
    ) {

        if (message == null
                || message.trim().isEmpty()) {

            callback.onError(
                    "Message Agent vide",
                    null
            );

            return;
        }


        repository.queryAgent(
                message.trim(),
                new AgentRepository.AgentCallback() {

                    @Override
                    public void onSuccess(
                            AgentResponse response
                    ) {

                        callback.onSuccess(
                                response
                        );
                    }


                    @Override
                    public void onError(
                            String message,
                            Throwable error
                    ) {

                        callback.onError(
                                message,
                                error
                        );
                    }
                }
        );
    }
}